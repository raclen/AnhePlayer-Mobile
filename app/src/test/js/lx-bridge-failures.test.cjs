// 验证洛雪预加载协议与异步回调，不依赖真实音源或 UI。
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const test = require('node:test')

const preload = fs.readFileSync(path.join(__dirname, '../../main/assets/script/user-api-preload.js'), 'utf8')
const key = 'test-runtime'
const flush = () => new Promise(resolve => setImmediate(resolve))

function createBridge(script) {
  let initialized = false
  const http = []
  const timers = []
  const results = []
  const cancelled = []
  const updateAlerts = []
  const sandbox = {
    console: { log() {} },
    __lx_native_call__(runtimeKey, event, data) {
      assert.equal(runtimeKey, key)
      if (event === 'request') http.push(JSON.parse(data))
      if (event === 'response') results.push(JSON.parse(data))
      if (event === 'cancelRequest') cancelled.push(JSON.parse(data))
      if (event === 'showUpdateAlert') updateAlerts.push(JSON.parse(data))
      if (event === 'init') initialized = true
    },
    __lx_native_call__set_timeout(id, delay, ownerKey) { timers.push({ id, ownerKey }) },
  }
  for (const name of ['utils_str2b64', 'utils_b642buf', 'utils_str2md5', 'utils_aes_encrypt', 'utils_rsa_encrypt']) {
    sandbox['__lx_native_call__' + name] = () => ''
  }
  const context = vm.createContext(sandbox)
  vm.runInContext(preload, context)
  vm.runInContext(`lx_setup('${key}', 'test-id', '测试音源', '', '1', '', '', '')`, context)
  vm.runInContext(script, context)
  if (!initialized) vm.runInContext(`lx.send('inited', { sources: { kw: { type: 'music', actions: ['musicUrl', 'lyric', 'pic'], qualitys: ['128k', '320k'] } } })`, context)

  return {
    http, timers, results, cancelled, updateAlerts,
    request(requestKey, action = 'musicUrl', source = 'kw', info = { type: '320k' }) {
      const data = { requestKey, data: { source, action, info } }
      assert.equal(sandbox.__lx_native__(key, 'request', JSON.stringify(data)), null)
    },
    respond(request, body, statusCode) {
      return sandbox.__lx_native__(key, 'response', JSON.stringify({
        requestKey: request.requestKey, error: null, response: { statusCode, body },
      }), request.ownerKey)
    },
    fire(timer) {
      return sandbox.__lx_native__(key, '__set_timeout__', String(timer.id), timer.ownerKey)
    },
    dispatch(action, data) {
      return sandbox.__lx_native__(key, action, data)
    },
    getGlobal(name) { return sandbox[name] },
  }
}

for (const action of ['musicUrl', 'lyric', 'pic']) {
  test(`纯文本错误页只让对应的 ${action} 回调失败`, async () => {
    const bridge = createBridge(`
      lx.on('request', ({ action }) => new Promise(resolve => {
        lx.request('https://example.invalid/api', {}, (_, res, body) => {
          const value = JSON.parse(body).value
          resolve(action === 'lyric' ? { lyric: value } : value)
        })
      }))
    `)

    bridge.request('failed', action)
    bridge.request('parallel', action)
    const [failed, parallel] = bridge.http
    const status = bridge.respond(failed, 'Internal Server Error', 500)
    assert.equal(status, 'dispatch_error')
    assert.equal(failed.ownerKey, 'failed')
    assert.equal(parallel.ownerKey, 'parallel')
    assert.equal(bridge.respond(failed, 'Internal Server Error', 500), null)
    assert.equal(bridge.respond(parallel, '{"value":"https://example.invalid/ok"}', 200), null)
    await flush()
    assert.deepEqual(bridge.results.map(({ requestKey, status }) => [requestKey, status]), [['parallel', true]])

    bridge.request('retry', action)
    assert.equal(bridge.respond(bridge.http[2], '{"value":"https://example.invalid/retry"}', 200), null)
    await flush()
    assert.equal(bridge.results.at(-1).requestKey, 'retry')
    assert.equal(bridge.results.at(-1).status, true)
  })
}

test('畸形桥接信封返回固定状态，不回显原始数据', () => {
  const bridge = createBridge('')
  assert.equal(bridge.dispatch('response', 'Internal Server Error'), 'invalid_payload')
})

test('取消函数幂等，已结束解析的 HTTP 与定时器回调不再运行', async () => {
  const bridge = createBridge(`
    lx.on('request', () => new Promise(() => {
      const cancel = lx.request('https://example.invalid/abort', { timeout: 6000 }, () => { throw Error('已取消') })
      cancel(); cancel()
      lx.request('https://example.invalid/discard', {}, () => { throw Error('所属解析已结束') })
      setTimeout(() => { throw Error('所属解析已结束') }, 10)
    }))
  `)
  bridge.request('finished-owner')
  assert.equal(bridge.http[0].options.timeout, 6000)
  assert.deepEqual(bridge.cancelled, [bridge.http[0].requestKey])
  assert.equal(bridge.respond(bridge.http[0], '', 200), null)
  assert.equal(bridge.dispatch('discardOwner', JSON.stringify('finished-owner')), null)
  assert.equal(bridge.respond(bridge.http[1], '', 200), null)
  assert.equal(bridge.fire(bridge.timers[0]), null)
  await flush()
  assert.deepEqual(bridge.results, [])
})

test('QQ 音质与当前音源取交集，平铺和 meta 中都保留文件 MID', async () => {
  const bridge = createBridge(`
    lx.send('inited', { sources: { tx: { type: 'music', actions: ['musicUrl'], qualitys: ['128k'] } } });
    lx.on('request', ({ source, info: { type, musicInfo } }) => {
      if (source !== 'tx' || type !== '128k' || musicInfo.songmid !== 'SongA' ||
          musicInfo.strMediaMid !== 'FileA' || musicInfo.meta.strMediaMid !== 'FileA' || !musicInfo._types['320k']) throw Error('参数不匹配');
      return 'https://example.invalid/qq.mp3';
    });
  `)
  const musicInfo = { songmid: 'SongA', strMediaMid: 'FileA', meta: { strMediaMid: 'FileA', qualitys: [{ type: '128k' }, { type: '320k' }], _qualitys: { '320k': {} } } }
  bridge.request('qq', 'musicUrl', 'tx', { type: '320k', musicInfo })
  await flush()
  assert.equal(bridge.results[0].result.data.type, '128k')
  bridge.request('no-common', 'musicUrl', 'tx', { type: 'flac', musicInfo: { ...musicInfo, meta: { qualitys: [{ type: 'flac' }] } } })
  await flush()
  assert.equal(bridge.results[1].status, false)
})

test('显式酷狗洛雪下载使用独立来源和下载音质，不向脚本传概念版凭据', async () => {
  const hash = 'abcdef0123456789abcdef0123456789'
  const bridge = createBridge(`
    lx.send('inited', { sources: { kg: { type: 'music', actions: ['musicUrl'], qualitys: ['128k', '320k'] } } });
    lx.on('request', ({ source, action, info: { type, musicInfo } }) => {
      if (source !== 'kg' || action !== 'musicUrl' || type !== '320k' || musicInfo.hash !== '${hash}' ||
          musicInfo.id !== '${hash}' || musicInfo.source !== 'kg' || JSON.stringify(musicInfo).includes('kgc_') ||
          'token' in musicInfo || 'userid' in musicInfo || 'url' in musicInfo) throw Error('下载参数不正确');
      return 'https://example.invalid/download.mp3';
    });
  `)
  const musicInfo = {
    id: hash, songmid: hash, hash, source: 'kg',
    meta: { qualitys: [{ type: '128k' }, { type: '320k' }], _qualitys: { '128k': {}, '320k': {} } },
  }
  bridge.request('kg-download', 'musicUrl', 'kg', { type: '320k', musicInfo })
  await flush()
  assert.equal(bridge.results[0].status, true)
  assert.equal(bridge.results[0].result.data.type, '320k')
  const unsupported = createBridge(`
    globalThis.unsupportedCalled = false;
    lx.send('inited', { sources: { tx: { type: 'music', actions: ['musicUrl'], qualitys: ['128k'] } } });
    lx.on('request', () => { globalThis.unsupportedCalled = true; return 'https://example.invalid/wrong-platform.mp3'; });
  `)
  unsupported.request('unsupported-kg', 'musicUrl', 'kg', { type: '320k', musicInfo })
  await flush()
  assert.equal(unsupported.results[0].status, false)
  assert.equal(unsupported.results[0].errorMessage, 'Source not supported: kg')
  assert.equal(unsupported.getGlobal('unsupportedCalled'), false)
})

test('HTTP 回调建立的定时器继承同一个请求归属', () => {
  const bridge = createBridge(`
    lx.on('request', () => new Promise(() => {
      lx.request('https://example.invalid/api', {}, () => {
        setTimeout(() => { throw new Error('内部回调异常') }, 10)
      })
    }))
  `)
  bridge.request('timer-owner')
  assert.equal(bridge.respond(bridge.http[0], '可以交给脚本处理的纯文本', 200), null)
  const timer = bridge.timers[0]
  assert.equal(timer.ownerKey, 'timer-owner')
  assert.equal(bridge.fire(timer), 'dispatch_error')
  assert.equal(bridge.fire(timer), null)
})

test('异步 HTTP 回调的 Promise 拒绝以脱敏错误结束原请求', async () => {
  const bridge = createBridge(`
    lx.on('request', () => new Promise(() => {
      lx.request('https://example.invalid/api', {}, async (_, res, body) => { throw new Error(body) })
    }))
  `)
  bridge.request('async-owner')
  assert.equal(bridge.respond(bridge.http[0], '不应泄露的上游正文', 500), null)
  await flush()
  assert.deepEqual(bridge.results, [{ requestKey: 'async-owner', status: false, errorMessage: '洛雪音源解析失败' }])
})

test('脚本仍可以主动使用纯文本或非 2xx HTTP 响应', async () => {
  const bridge = createBridge(`
    lx.on('request', () => new Promise(resolve => {
      lx.request('https://example.invalid/api', {}, (error, { statusCode }, body) => {
        if (error || statusCode !== 404) throw new Error('HTTP 状态未透传')
        resolve(body)
      })
    }))
  `)
  bridge.request('text-ok')
  bridge.respond(bridge.http[0], 'https://example.invalid/from-text', 404)
  await flush()
  assert.equal(bridge.results[0].result.data.url, 'https://example.invalid/from-text')
})

test('updateAlert 只允许发送一次并过滤非 http(s) 链接', () => {
  const valid = createBridge(`
    lx.send('updateAlert', { log: '修复取流问题', updateUrl: 'https://example.invalid/new.js' })
    lx.send('updateAlert', { log: '重复通知' }).catch(() => {})
  `)
  assert.deepEqual(valid.updateAlerts, [
    { log: '修复取流问题', updateUrl: 'https://example.invalid/new.js', name: '测试音源' },
  ])

  const unsafe = createBridge(`
    lx.send('updateAlert', { log: '仅说明', updateUrl: 'javascript:alert(1)' })
  `)
  assert.equal(unsafe.updateAlerts.length, 1)
  assert.equal(unsafe.updateAlerts[0].log, '仅说明')
  assert.equal(unsafe.updateAlerts[0].updateUrl, undefined)
})
