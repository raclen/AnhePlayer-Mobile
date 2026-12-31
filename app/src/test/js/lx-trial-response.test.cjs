// 只验证洛雪桥接对显式试听标记的拒绝协议，不运行真实音源、不请求外部资源，也不涉及 UI。
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const test = require('node:test')

const preload = fs.readFileSync(path.join(__dirname, '../../main/assets/script/user-api-preload.js'), 'utf8')
const TRIAL_ERROR = 'Trial audio is not supported'
const GENERIC_ERROR = '洛雪音源解析失败'
const flush = () => new Promise(resolve => setImmediate(resolve))

async function resolveMusicUrl(handlerResult, options = {}) {
  const {
    source = 'tx',
    requested = 'flac',
    declared = ['128k', '320k', 'flac'],
    requestKey = 'trial-request',
  } = options
  const events = []
  const responses = []
  const calls = []
  const sandbox = {
    console: { log() {} },
    __lx_native_call__(runtimeKey, event, data) {
      assert.equal(runtimeKey, 'trial-test')
      const payload = JSON.parse(data)
      events.push({ event, data: payload })
      if (event === 'response') responses.push(payload)
    },
  }
  for (const name of ['set_timeout', 'utils_str2b64', 'utils_b642buf', 'utils_str2md5', 'utils_aes_encrypt', 'utils_rsa_encrypt']) {
    sandbox['__lx_native_call__' + name] = () => ''
  }
  const context = vm.createContext(sandbox)
  vm.runInContext(preload, context)
  vm.runInContext("lx_setup('trial-test', 'test-id', '试听测试音源', '', '1', '', '', '')", context)
  await sandbox.lx.send('inited', {
    sources: { [source]: { type: 'music', actions: ['musicUrl'], qualitys: declared } },
  })
  assert.equal(events.find(item => item.event === 'init')?.data.status, true)
  await sandbox.lx.on('request', request => {
    calls.push(JSON.parse(JSON.stringify(request)))
    if (typeof handlerResult == 'function') return handlerResult(request)
    return handlerResult
  })
  const dispatchResult = sandbox.__lx_native__('trial-test', 'request', JSON.stringify({
    requestKey,
    data: {
      source,
      action: 'musicUrl',
      info: { type: requested, musicInfo: { id: 'song-1', source, songmid: 'song-1' } },
    },
  }))
  assert.equal(dispatchResult, null)
  await flush()
  assert.equal(responses.length, 1)
  return { response: responses[0], calls, events }
}

test('顶层显式试听标记通过桥接 response 返回唯一固定错误', async () => {
  const url = 'https://cdn.example/audio.flac'
  const markers = [
    { freeTrialInfo: { start: 0, end: 30 } },
    { freeTrialInfo: { start: 30, end: 60 } },
    { freeTrialInfo: { start: 0, end: '30' } },
    { freeTrialInfo: { duration: 30 } },
    { freeTrialInfo: true },
    { trial: true },
    { trial: 1 },
    { trial: 'true' },
    { trial: { start: 0, end: 30 } },
    { isTrial: true },
    { isTrial: 1 },
    { isTrial: '1' },
    { freeTrial: true },
    { isFreeTrial: true },
    { trialOnly: true },
    { trialInfo: { start: 0, end: 30 } },
    { isPreview: true },
  ]
  for (const marker of markers) {
    const { response } = await resolveMusicUrl({ url, ...marker })
    assert.equal(response.status, false, JSON.stringify(marker))
    assert.equal(response.requestKey, 'trial-request')
    assert.equal(response.errorMessage, TRIAL_ERROR)
    assert.equal('result' in response, false)
  }
})

test('nested data 以及顶层与 data 交叉的试听标记同样被拒绝', async () => {
  const nestedUrl = 'https://cdn.example/nested.flac'
  const cases = [
    { data: { url: nestedUrl, freeTrialInfo: { start: 0, end: 30 } } },
    { data: { url: nestedUrl, trial: true } },
    { data: { url: nestedUrl, isTrial: true } },
    { data: { url: nestedUrl, isTrial: '1' } },
    { data: { url: nestedUrl, trialInfo: { start: 0, end: 30 } } },
    { freeTrialInfo: { start: 0, end: 30 }, data: { url: nestedUrl } },
    { trial: true, data: { url: nestedUrl } },
    { url: 'https://cdn.example/top.flac', data: { isTrial: true } },
    { url: 'https://cdn.example/top.flac', data: { freeTrialInfo: { start: 0, end: 30 } } },
  ]
  for (const audioResponse of cases) {
    const { response } = await resolveMusicUrl(audioResponse)
    assert.equal(response.status, false, JSON.stringify(audioResponse))
    assert.equal(response.errorMessage, TRIAL_ERROR)
    assert.equal('result' in response, false)
  }
})

test('false、0、null、空对象和零长度区间不会误判为试听', async () => {
  const url = 'https://cdn.example/normal.flac'
  const cases = [
    { url, freeTrialInfo: false },
    { url, freeTrialInfo: null },
    { url, freeTrialInfo: 0 },
    { url, freeTrialInfo: '' },
    { url, freeTrialInfo: 'false' },
    { url, freeTrialInfo: '0' },
    { url, freeTrialInfo: {} },
    { url, freeTrialInfo: [] },
    { url, freeTrialInfo: { start: 0, end: 0 } },
    { url, freeTrialInfo: { start: 30, end: 30 } },
    { url, freeTrialInfo: { start: 60, end: 30 } },
    { url, freeTrialInfo: { start: 0, end: '0' } },
    { url, freeTrialInfo: { start: 0 } },
    { url, freeTrialInfo: { trial: false, isTrial: 0, duration: 0 } },
    { url, trial: false },
    { url, trial: 0 },
    { url, trial: null },
    { url, trial: '' },
    { url, trial: 'false' },
    { url, trial: '0' },
    { url, trial: [] },
    { url, trial: {} },
    { url, trial: { start: 0, end: 0 } },
    { url, isTrial: false },
    { url, isTrial: 0 },
    { url, isTrial: 'false' },
    { url, isTrial: '0' },
    { url, isFreeTrial: false },
    { url, freeTrial: 0 },
    { url, trialOnly: false },
    { url, trialInfo: {} },
    { url, trialInfo: { start: 0, end: 0 } },
    { url, isPreview: false },
    { data: { url: 'https://cdn.example/nested-normal.flac', freeTrialInfo: null, trial: false, isTrial: 0 } },
    { data: { url: 'https://cdn.example/nested-normal.flac', freeTrialInfo: {} } },
  ]
  for (const audioResponse of cases) {
    const { response } = await resolveMusicUrl(audioResponse)
    assert.equal(response.status, true, JSON.stringify(audioResponse))
    const expectedUrl = typeof audioResponse.url == 'string' ? audioResponse.url : audioResponse.data.url
    assert.equal(response.result.data.url, expectedUrl)
    assert.equal(response.result.data.type, 'flac')
  }
})

test('不凭 URL 关键词、音质或未知单位 duration 猜测试听', async () => {
  const cases = [
    'https://cdn.example/trial/preview-free-trial-30s.mp3',
    { url: 'https://cdn.example/trial/preview-free-trial-30s.mp3' },
    { url: 'https://cdn.example/preview.flac', type: '128k', duration: 30 },
    { url: 'https://cdn.example/preview.flac', type: 'flac', duration: 30000 },
    { data: { url: 'https://cdn.example/preview.flac', duration: 30, quality: '128k' } },
    { url: 'https://cdn.example/freeTrialInfo.mp3', freeTrialInfo: { start: 0, end: 0 }, duration: 30 },
    { url: 'https://cdn.example/normal.flac', isTrial: false, trial: 0, duration: 30 },
  ]
  for (const audioResponse of cases) {
    const { response } = await resolveMusicUrl(audioResponse)
    assert.equal(response.status, true, JSON.stringify(audioResponse))
    const expectedUrl = typeof audioResponse == 'string' ? audioResponse : (audioResponse.url ?? audioResponse.data.url)
    assert.equal(response.result.data.url, expectedUrl)
  }
})

test('普通 URL 字符串与正常对象的 typeReported/ekey 兼容行为不变', async () => {
  const stringResult = await resolveMusicUrl('https://cdn.example/plain.mp3')
  assert.deepEqual(stringResult.response, {
    requestKey: 'trial-request',
    status: true,
    result: {
      source: 'tx',
      action: 'musicUrl',
      data: { type: 'flac', url: 'https://cdn.example/plain.mp3' },
    },
  })

  const typed = await resolveMusicUrl({ url: 'https://cdn.example/typed.flac', type: '320k', ekey: 'QMC_KEY' })
  assert.deepEqual(typed.response.result.data, {
    type: '320k',
    url: 'https://cdn.example/typed.flac',
    typeReported: true,
    ekey: 'QMC_KEY',
  })

  const nested = await resolveMusicUrl({ data: { url: 'https://cdn.example/nested.mflac', type: '320k', ek: 'NESTED_KEY' } })
  assert.deepEqual(nested.response.result.data, {
    type: '320k',
    url: 'https://cdn.example/nested.mflac',
    typeReported: true,
    ekey: 'NESTED_KEY',
  })

  const onlyUrl = await resolveMusicUrl({ url: 'https://cdn.example/only.mp3' })
  assert.deepEqual(onlyUrl.response.result.data, {
    type: 'flac',
    url: 'https://cdn.example/only.mp3',
  })
  assert.equal(onlyUrl.response.result.data.typeReported, undefined)

  const aliasKey = await resolveMusicUrl({ url: 'https://cdn.example/key.mp3', key: 'ALIAS_KEY', type: '128k' })
  assert.deepEqual(aliasKey.response.result.data, {
    type: '128k',
    url: 'https://cdn.example/key.mp3',
    typeReported: true,
    ekey: 'ALIAS_KEY',
  })
})

test('脚本异常与非法响应保持固定脱敏错误，不冒用试听错误文本', async () => {
  const handlers = [
    () => { throw new Error(TRIAL_ERROR) },
    async () => { throw new Error(TRIAL_ERROR) },
    () => Promise.reject(new Error(TRIAL_ERROR)),
    () => { throw new Error('上游返回的任意错误正文') },
    () => ({ url: 'javascript:alert(1)', trial: false }),
    () => ({ url: 'https://cdn.example/audio.flac', ekey: 12345 }),
    () => null,
  ]
  for (const handler of handlers) {
    const { response } = await resolveMusicUrl(handler)
    assert.equal(response.status, false)
    assert.equal(response.requestKey, 'trial-request')
    assert.equal(response.errorMessage, GENERIC_ERROR)
    assert.equal('result' in response, false)
  }
})
