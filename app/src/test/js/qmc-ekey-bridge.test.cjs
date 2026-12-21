// 只验证洛雪脚本 musicUrl 的 QMC ekey 透传与安全校验协议，不涉及 UI。
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')

const preload = fs.readFileSync(path.join(__dirname, '../../main/assets/script/user-api-preload.js'), 'utf8')

async function runMusicUrlCase(handlerReturn) {
  const responses = []
  const sandbox = {
    console: { log() {} },
    __lx_native_call__(key, event, data) { responses.push({ event, data: JSON.parse(data) }) },
  }
  for (const name of ['set_timeout', 'utils_str2b64', 'utils_b642buf', 'utils_str2md5', 'utils_aes_encrypt', 'utils_rsa_encrypt']) {
    sandbox['__lx_native_call__' + name] = () => ''
  }
  const context = vm.createContext(sandbox)
  vm.runInContext(preload, context)
  vm.runInContext("lx_setup('test-key', 'test-id', 'QMC测试音源', '', '1', '', '', '')", context)
  await sandbox.lx.send('inited', {
    sources: {
      tx: { type: 'music', actions: ['musicUrl'], qualitys: ['128k', '320k', 'flac'] },
    },
  })
  await sandbox.lx.on('request', async () => handlerReturn)
  sandbox.__lx_native__('test-key', 'request', JSON.stringify({
    requestKey: 'qmc-req',
    data: {
      source: 'tx',
      action: 'musicUrl',
      info: { type: 'flac', musicInfo: { id: 'tx_1', source: 'tx', songmid: '001' } },
    },
  }))
  await new Promise(resolve => setImmediate(resolve))
  return responses.find(r => r.event === 'response').data
}

;(async () => {
  // 1. 传统纯字符串 URL 保持完全兼容
  const plainRes = await runMusicUrlCase('https://cdn.example/plain.flac?vkey=1')
  assert.equal(plainRes.status, true)
  assert.equal(plainRes.result.data.url, 'https://cdn.example/plain.flac?vkey=1')
  assert.equal(plainRes.result.data.type, 'flac')
  assert.equal(plainRes.result.data.ekey, undefined)

  // 2. 标准对象返回 { url, ekey }
  const objRes = await runMusicUrlCase({
    url: 'https://cdn.example/F0001.mflac?vkey=1',
    ekey: 'UVFNdXNpYyBFbmNWMixLZXk6TEST',
  })
  assert.equal(objRes.status, true)
  assert.equal(objRes.result.data.url, 'https://cdn.example/F0001.mflac?vkey=1')
  assert.equal(objRes.result.data.ekey, 'UVFNdXNpYyBFbmNWMixLZXk6TEST')
  assert.equal(objRes.result.data.type, 'flac')

  // 3. 字段别名 { url, key, type }
  const aliasRes = await runMusicUrlCase({
    url: 'https://cdn.example/O6001.mgg?vkey=2',
    key: 'ALIAS_KEY_VALUE',
    type: '320k',
  })
  assert.equal(aliasRes.status, true)
  assert.equal(aliasRes.result.data.ekey, 'ALIAS_KEY_VALUE')
  assert.equal(aliasRes.result.data.type, '320k')

  // 4. 嵌套 data 对象 { data: { url, ek } }
  const nestedRes = await runMusicUrlCase({
    data: {
      url: 'https://cdn.example/C4001.mmp4?vkey=3',
      ek: 'NESTED_EK_VALUE',
    },
  })
  assert.equal(nestedRes.status, true)
  assert.equal(nestedRes.result.data.url, 'https://cdn.example/C4001.mmp4?vkey=3')
  assert.equal(nestedRes.result.data.ekey, 'NESTED_EK_VALUE')

  // 5. 非法协议 / 非字符串 ekey / 超长 ekey 均被拒绝
  for (const invalid of [
    { url: 'javascript:alert(1)', ekey: 'abc' },
    { url: 'https://cdn.example/a.mflac', ekey: 12345 },
    { url: 'https://cdn.example/a.mflac', ekey: 'A'.repeat(5000) },
    null,
  ]) {
    const failed = await runMusicUrlCase(invalid)
    assert.equal(failed.status, false)
  }

  console.log('QMC ekey 洛雪桥接协议验证通过：8 个场景全部通过')
})().catch(error => {
  console.error(error)
  process.exitCode = 1
})
