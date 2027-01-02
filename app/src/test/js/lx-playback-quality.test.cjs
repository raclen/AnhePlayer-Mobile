// 仅验证本地洛雪桥接的选质协议，不运行真实音源、不请求音频，也不涉及 UI。
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const test = require('node:test')

const preload = fs.readFileSync(path.join(__dirname, '../../main/assets/script/user-api-preload.js'), 'utf8')
const allQualities = ['128k', '320k', 'flac', 'flac24bit']

async function resolveQuality({ source = 'wy', requested = 'flac', declared = allQualities, musicInfo = {}, audioResponse = 'https://example.invalid/audio' } = {}) {
  const responses = []
  const calls = []
  const sandbox = {
    console: { log() {} },
    __lx_native_call__(key, event, data) {
      if (event === 'response') responses.push(JSON.parse(data))
    },
  }
  for (const name of ['set_timeout', 'utils_str2b64', 'utils_b642buf', 'utils_str2md5', 'utils_aes_encrypt', 'utils_rsa_encrypt']) {
    sandbox['__lx_native_call__' + name] = () => ''
  }
  const context = vm.createContext(sandbox)
  vm.runInContext(preload, context)
  vm.runInContext("lx_setup('quality-test', 'test-id', '音质测试', '', '1', '', '', '')", context)
  await sandbox.lx.send('inited', {
    sources: { [source]: { type: 'music', actions: ['musicUrl'], qualitys: declared } },
  })
  await sandbox.lx.on('request', request => {
    calls.push(JSON.parse(JSON.stringify(request)))
    return audioResponse
  })
  sandbox.__lx_native__('quality-test', 'request', JSON.stringify({
    requestKey: 'quality-request',
    data: { source, action: 'musicUrl', info: { type: requested, musicInfo } },
  }))
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(responses.length, 1)
  return { response: responses[0], calls }
}

function placeholder(source) {
  return {
    id: 'original-id', source, songmid: 'original-id',
    meta: { songId: 'original-id', albumName: '原专辑', qualitys: [{ type: '128k', size: null }], _qualitys: { '128k': { size: null } } },
  }
}

for (const source of ['wy', 'kg', 'tx', 'kw']) {
  for (const requested of ['320k', 'flac', 'flac24bit']) {
    test(`${source} 的合成 128k 占位不能覆盖 ${requested} 播放设置`, async () => {
      const musicInfo = placeholder(source)
      const original = JSON.stringify(musicInfo)
      const { response, calls } = await resolveQuality({ source, requested, musicInfo })
      assert.equal(response.status, true)
      assert.equal(calls[0].info.type, requested)
      assert.equal(response.result.data.type, requested)
      const forwarded = calls[0].info.musicInfo
      assert.deepEqual(forwarded.meta.qualitys, [])
      assert.deepEqual(forwarded.meta._qualitys, {})
      assert.equal(forwarded.meta.albumName, '原专辑')
      assert.equal(forwarded.songmid, 'original-id')
      if (source === 'tx') {
        assert.deepEqual(forwarded.types, [])
        assert.deepEqual(forwarded._types, {})
      }
      assert.equal(JSON.stringify(musicInfo), original)
    })
  }
}

test('已恢复的旧歌单平铺占位字段也不能误导脚本', async () => {
  const musicInfo = placeholder('tx')
  musicInfo.types = [{ type: '128k' }]
  musicInfo._types = { '128k': {} }
  const { calls } = await resolveQuality({ source: 'tx', musicInfo })
  assert.equal(calls[0].info.type, 'flac')
  assert.deepEqual(calls[0].info.musicInfo.types, [])
  assert.deepEqual(calls[0].info.musicInfo._types, {})
})

test('完全未知的音质仍优先请求用户所选无损', async () => {
  const { calls } = await resolveQuality()
  assert.equal(calls[0].info.type, 'flac')
})

test('只有旧平铺占位字段时也会在脚本副本中清除', async () => {
  const musicInfo = { id: 'legacy-id', types: [{ type: '128k' }], _types: { '128k': {} } }
  const { calls } = await resolveQuality({ musicInfo })
  assert.equal(calls[0].info.type, 'flac')
  assert.deepEqual(calls[0].info.musicInfo, { id: 'legacy-id', types: [], _types: {} })
})

test('用户主动选择标准音质时不会因为清理占位而升级', async () => {
  const { calls } = await resolveQuality({ requested: '128k', musicInfo: placeholder('wy') })
  assert.equal(calls[0].info.type, '128k')
})

test('音源仅声明无损时合成 128k 不会导致空交集失败', async () => {
  const { response, calls } = await resolveQuality({ declared: ['flac'], musicInfo: placeholder('wy') })
  assert.equal(response.status, true)
  assert.equal(calls[0].info.type, 'flac')
})

test('请求无损但音源明确返回低档时不伪造无损结果', async () => {
  const { response, calls } = await resolveQuality({
    musicInfo: placeholder('wy'),
    audioResponse: { url: 'https://example.invalid/actual-standard', type: '128k' },
  })
  assert.equal(calls[0].info.type, 'flac')
  assert.equal(response.result.data.type, '128k')
  assert.equal(response.result.data.typeReported, true)
})

test('默认 320k 取流识别脚本 quality 报告的降档，优先于回显的 type', async () => {
  const url = 'https://example.invalid/low'
  for (const audioResponse of [{ url, quality: '128k', type: '320k' }, { data: { url, quality: ' 128K ' } }]) {
    const { response, calls } = await resolveQuality({ requested: '320k', audioResponse })
    assert.equal(calls[0].info.type, '320k')
    assert.deepEqual(response.result.data, { url, type: '128k', typeReported: true })
  }
})

test('脚本只返回 URL，桥接填入的档位不能冒充音源报告', async () => {
  for (const audioResponse of ['https://example.invalid/audio', { url: 'https://example.invalid/audio' }]) {
    const { response } = await resolveQuality({ requested: 'flac', audioResponse })
    assert.equal(response.result.data.type, 'flac')
    assert.equal(response.result.data.typeReported, undefined)
  }
})

for (const detail of [
  { qualitys: [{ type: '128k', size: '4000000' }] },
  { _qualitys: { '128k': { size: '4000000' } } },
  { qualitys: [{ type: '128k', hash: 'original-hash' }] },
  { _qualitys: { '128k': { hash: 'original-hash' } } },
]) {
  test(`带真实大小或 hash 的单档 128k 仍保留限制：${JSON.stringify(detail)}`, async () => {
    const musicInfo = placeholder('kg')
    Object.assign(musicInfo.meta, detail)
    const { response, calls } = await resolveQuality({ source: 'kg', musicInfo })
    assert.equal(response.status, true)
    assert.equal(calls[0].info.type, '128k')
    assert.deepEqual(calls[0].info.musicInfo.meta, musicInfo.meta)
  })
}

test('音源只声明标准音质时不能强行请求无损', async () => {
  const { calls } = await resolveQuality({ declared: ['128k'], musicInfo: placeholder('wy') })
  assert.equal(calls[0].info.type, '128k')
})

test('音源不支持 Hi-Res 时降到支持的无损，不直接落到 128k', async () => {
  const { calls } = await resolveQuality({ requested: 'flac24bit', declared: ['128k', '320k', 'flac'], musicInfo: placeholder('wy') })
  assert.equal(calls[0].info.type, 'flac')
})

test('歌曲真实的多档音质与音源声明取交集并选择最近的低档', async () => {
  const musicInfo = { meta: { qualitys: [{ type: '128k' }, { type: '320k' }], _qualitys: {} } }
  const { calls } = await resolveQuality({ musicInfo })
  assert.equal(calls[0].info.type, '320k')
  assert.deepEqual(calls[0].info.musicInfo.meta, musicInfo.meta)
})

test('歌曲和音源的真实音质无交集时不调用脚本', async () => {
  const musicInfo = { meta: { qualitys: [{ type: 'flac' }], _qualitys: {} } }
  const { response, calls } = await resolveQuality({ declared: ['128k'], musicInfo })
  assert.equal(response.status, false)
  assert.deepEqual(calls, [])
})
