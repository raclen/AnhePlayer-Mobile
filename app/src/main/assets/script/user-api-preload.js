'use strict'

globalThis.lx_setup = (key, id, name, description, version, author, homepage, rawScript) => {
  delete globalThis.lx_setup
  const _nativeCall = globalThis.__lx_native_call__
  delete globalThis.__lx_native_call__
  const checkLength = (str, length = 1048576) => {
    if (typeof str == 'string' && str.length > length) throw new Error('Input too long')
    return str
  }
  const nativeFuncNames = [
    '__lx_native_call__set_timeout',
    '__lx_native_call__utils_str2b64',
    '__lx_native_call__utils_b642buf',
    '__lx_native_call__utils_str2md5',
    '__lx_native_call__utils_aes_encrypt',
    '__lx_native_call__utils_rsa_encrypt',
  ]
  const nativeFuncs = {}
  for (const name of nativeFuncNames) {
    const nativeFunc = globalThis[name]
    delete globalThis[name]
    nativeFuncs[name.replace('__lx_native_call__', '')] = (...args) => {
      for (const arg of args) checkLength(arg)
      return nativeFunc(...args)
    }
  }
  // const set_timeout = globalThis.__lx_native_call__set_timeout
  // delete globalThis.__lx_native_call__set_timeout
  // const utils_str2b64 = globalThis.__lx_native_call__utils_str2b64
  // delete globalThis.__lx_native_call__utils_str2b64
  // const utils_b642buf = globalThis.__lx_native_call__utils_b642buf
  // delete globalThis.__lx_native_call__utils_b642buf
  // const utils_str2md5 = globalThis.__lx_native_call__utils_str2md5
  // delete globalThis.__lx_native_call__utils_str2md5
  // const utils_aes_encrypt = globalThis.__lx_native_call__utils_aes_encrypt
  // delete globalThis.__lx_native_call__utils_aes_encrypt
  // const utils_rsa_encrypt = globalThis.__lx_native_call__utils_rsa_encrypt
  // delete globalThis.__lx_native_call__utils_rsa_encrypt
  const KEY_PREFIX = {
    publicKeyStart: '-----BEGIN PUBLIC KEY-----',
    publicKeyEnd: '-----END PUBLIC KEY-----',
    privateKeyStart: '-----BEGIN PRIVATE KEY-----',
    privateKeyEnd: '-----END PRIVATE KEY-----',
  }
  const RSA_PADDING = {
    OAEPWithSHA1AndMGF1Padding: 'RSA/ECB/OAEPWithSHA1AndMGF1Padding',
    NoPadding: 'RSA/ECB/NoPadding',
  }
  const AES_MODE = {
    CBC_128_PKCS7Padding: 'AES/CBC/PKCS7Padding',
    ECB_128_NoPadding: 'AES',
  }
  const nativeCall = (action, data) => {
    data = JSON.stringify(data)
    // console.log('nativeCall', action, data)
    checkLength(data, 2097152)
    _nativeCall(key, action, data)
  }

  const callbacks = new Map()
  // 只为当前正在执行的桥接调用保留归属，不能用「最后一次请求」推断并发回调。
  let activeRequestKey
  let timeoutId = 0
  const _setTimeout = (callback, timeout = 0, ...params) => {
    if (typeof callback !== 'function') throw new Error('callback required a function')
    if (typeof timeout !== 'number' || timeout < 0) throw new Error('timeout required a number')
    if (timeoutId > 90000000000) throw new Error('max timeout')
    const id = timeoutId++
    callbacks.set(id, {
      callback(...args) {
        // eslint-disable-next-line n/no-callback-literal
        return callback(...args)
      },
      params,
      ownerKey: activeRequestKey,
    })
    nativeFuncs.set_timeout(id, parseInt(timeout), activeRequestKey ?? null)
    return id
  }
  const _clearTimeout = (id) => {
    const tagret = callbacks.get(id)
    if (!tagret) return
    callbacks.delete(id)
  }
  const handleSetTimeout = (id) => {
    const tagret = callbacks.get(id)
    if (!tagret) return
    callbacks.delete(id)
    handleCallbackResult(tagret.callback(...tagret.params))
  }

  // 将字节数组解码为字符串（UTF-8）
  function bytesToString(bytes) {
    let result = ''
    let i = 0
    while (i < bytes.length) {
      const byte = bytes[i]
      if (byte < 128) {
        result += String.fromCharCode(byte)
        i++
      } else if (byte >= 192 && byte < 224) {
        result += String.fromCharCode(((byte & 31) << 6) | (bytes[i + 1] & 63))
        i += 2
      } else {
        result += String.fromCharCode(((byte & 15) << 12) | ((bytes[i + 1] & 63) << 6) | (bytes[i + 2] & 63))
        i += 3
      }
    }
    return result
  }
  // 将字符串编码为字节数组（UTF-8）
  function stringToBytes(inputString) {
    const bytes = []
    for (let i = 0; i < inputString.length; i++) {
      const charCode = inputString.charCodeAt(i)
      if (charCode < 128) {
        bytes.push(charCode)
      } else if (charCode < 2048) {
        bytes.push((charCode >> 6) | 192)
        bytes.push((charCode & 63) | 128)
      } else {
        bytes.push((charCode >> 12) | 224)
        bytes.push(((charCode >> 6) & 63) | 128)
        bytes.push((charCode & 63) | 128)
      }
    }
    return bytes
  }

  const NATIVE_EVENTS_NAMES = {
    init: 'init',
    showUpdateAlert: 'showUpdateAlert',
    request: 'request',
    cancelRequest: 'cancelRequest',
    response: 'response',
    // 'utils.crypto.aesEncrypt': 'utils.crypto.aesEncrypt',
    // 'utils.crypto.rsaEncrypt': 'utils.crypto.rsaEncrypt',
    // 'utils.crypto.randomBytes': 'utils.crypto.randomBytes',
    // 'utils.crypto.md5': 'utils.crypto.md5',
    // 'utils.buffer.from': 'utils.buffer.from',
    // 'utils.buffer.bufToString': 'utils.buffer.bufToString',
    // 'utils.zlib.inflate': 'utils.zlib.inflate',
    // 'utils.zlib.deflate': 'utils.zlib.deflate',
  }
  const EVENT_NAMES = {
    request: 'request',
    inited: 'inited',
    updateAlert: 'updateAlert',
  }
  const eventNames = Object.values(EVENT_NAMES)
  const events = {
    request: null,
  }
  const allSources = ['kw', 'kg', 'tx', 'wy', 'mg', 'qs', 'qishui', 'local']
  let declaredSources = {}
  const supportQualitys = {
    kw: ['128k', '320k', 'flac', 'flac24bit'],
    kg: ['128k', '320k', 'flac', 'flac24bit'],
    tx: ['128k', '320k', 'flac', 'flac24bit'],
    wy: ['128k', '320k', 'flac', 'flac24bit'],
    mg: ['128k', '320k', 'flac', 'flac24bit'],
    qs: ['128k', '320k', 'flac', 'flac24bit'],
    qishui: ['128k', '320k', 'flac', 'flac24bit'],
    local: [],
  }
  const supportActions = {
    // 允许音源脚本提供歌词与封面，下载时会把它们写入音频文件
    kw: ['musicUrl', 'lyric', 'pic'],
    kg: ['musicUrl', 'lyric', 'pic'],
    tx: ['musicUrl', 'lyric', 'pic'],
    wy: ['musicUrl', 'lyric', 'pic'],
    mg: ['musicUrl', 'lyric', 'pic'],
    xm: ['musicUrl', 'lyric', 'pic'],
    qs: ['musicUrl', 'lyric', 'pic'],
    qishui: ['musicUrl', 'lyric', 'pic'],
    local: ['musicUrl', 'lyric', 'pic'],
  }

  const TRIAL_AUDIO_ERROR_MESSAGE = 'Trial audio is not supported'
  const TRIAL_AUDIO_REJECTED = Symbol('trial-audio-rejected')
  const TRIAL_FLAG_KEYS = [
    'trial', 'isTrial', 'is_trial',
    'freeTrial', 'free_trial', 'isFreeTrial', 'is_free_trial',
    'trialOnly', 'trial_only', 'isTrialOnly', 'is_trial_only', 'onlyTrial', 'only_trial',
    'preview', 'isPreview', 'is_preview', 'previewOnly', 'preview_only',
  ]
  const TRIAL_MARKER_KEYS = [
    ...TRIAL_FLAG_KEYS,
    'freeTrialInfo', 'free_trial_info', 'trialInfo', 'trial_info',
  ]
  const isPlainObject = (value) => value != null && typeof value == 'object' && !Array.isArray(value)
  const toTrialNumber = (value) => {
    if (typeof value == 'number') return Number.isFinite(value) ? value : null
    if (typeof value == 'string' && value.trim() !== '') {
      const number = Number(value)
      return Number.isFinite(number) ? number : null
    }
    return null
  }
  const isPositiveTrialFlag = (value) => {
    if (value === true) return true
    if (typeof value == 'string' && value.trim().toLowerCase() === 'true') return true
    const number = toTrialNumber(value)
    return number != null && number > 0
  }
  // 只认明确的正向试听信息；false、0、null、空对象和零长度区间都保持非试听。
  const hasPositiveTrialInfo = (value) => {
    if (isPositiveTrialFlag(value)) return true
    if (!isPlainObject(value)) return false
    for (const key of TRIAL_FLAG_KEYS) {
      if (Object.prototype.hasOwnProperty.call(value, key) && isPositiveTrialFlag(value[key])) return true
    }
    const start = toTrialNumber(value.start ?? value.startTime ?? value.start_time ?? value.begin ?? value.from)
    const end = toTrialNumber(value.end ?? value.endTime ?? value.end_time ?? value.stop ?? value.to)
    if (end != null && end > 0 && (start == null || end > start)) return true
    const duration = toTrialNumber(value.duration ?? value.length ?? value.trialDuration ?? value.trial_duration ?? value.seconds)
    return duration != null && duration > 0
  }
  const hasExplicitTrialSignal = (value) => {
    if (!isPlainObject(value)) return false
    for (const key of TRIAL_MARKER_KEYS) {
      if (Object.prototype.hasOwnProperty.call(value, key) && hasPositiveTrialInfo(value[key])) return true
    }
    return false
  }

  const verifyMusicUrlResponse = (response, fallbackType) => {
    if (typeof response == 'string') {
      if (!response || response.length > 4096 || !/^https?:/.test(response)) throw new Error('failed')
      return {
        type: fallbackType,
        url: response,
      }
    }
    if (!response || typeof response != 'object') throw new Error('failed')
    const nestedData = isPlainObject(response.data) ? response.data : null
    if (hasExplicitTrialSignal(response) || (nestedData && hasExplicitTrialSignal(nestedData))) {
      throw TRIAL_AUDIO_REJECTED
    }
    const payload = (typeof response.url != 'string' && response.data && typeof response.data == 'object')
      ? response.data
      : response
    const url = payload.url
    if (typeof url != 'string' || !url || url.length > 4096 || !/^https?:/.test(url)) throw new Error('failed')
    // 有的脚本用 quality 报告实际档位，type 只是回显请求；仅认可标准音质名称。
    const reported = [payload.quality, payload.type]
      .map(value => typeof value == 'string' && value.length <= 32 ? value.trim().toLowerCase() : '')
      .find(value => ['128k', '320k', 'flac', 'flac24bit'].includes(value))
    const rawEkey = payload.ekey ?? payload.key ?? payload.ek
    const data = {
      type: reported || fallbackType,
      url,
    }
    // 兼容只返回 URL 的脚本，但不能把请求档位当作音源证实的档位。
    if (reported) data.typeReported = true
    if (rawEkey != null && rawEkey !== '') {
      if (typeof rawEkey != 'string' || rawEkey.length > 4096) throw new Error('failed')
      data.ekey = rawEkey
    }
    return data
  }

  const verifyLyricInfo = (info) => {
    if (typeof info != 'object' || typeof info.lyric != 'string') throw new Error('failed')
    if (info.lyric.length > 51200) throw new Error('failed')
    return {
      lyric: info.lyric,
      tlyric: (typeof info.tlyric == 'string' && info.tlyric.length < 5120) ? info.tlyric : null,
      rlyric: (typeof info.rlyric == 'string' && info.rlyric.length < 5120) ? info.rlyric : null,
      lxlyric: (typeof info.lxlyric == 'string' && info.lxlyric.length < 8192) ? info.lxlyric : null,
    }
  }

  const requestQueue = new Map()
  const activeOwners = new Set()
  let httpSerial = 0
  let isInitedApi = false
  let isShowedUpdateAlert = false

  const failRequest = (requestKey, trialRejected = false) => {
    if (!activeOwners.has(requestKey)) return
    nativeCall(NATIVE_EVENTS_NAMES.response, {
      requestKey,
      status: false,
      errorMessage: trialRejected ? TRIAL_AUDIO_ERROR_MESSAGE : '洛雪音源解析失败',
    })
  }
  const handleCallbackResult = (result) => {
    if (result == null || typeof result.then !== 'function') return
    const requestKey = activeRequestKey
    Promise.resolve(result).catch(() => {
      if (requestKey != null) failRequest(requestKey)
    })
  }

  const sendNativeRequest = (url, options, callback) => {
    const requestKey = String(++httpSerial)
    const requestInfo = {
      aborted: false,
      abort: () => {
        if (!requestQueue.delete(requestKey)) return
        requestInfo.aborted = true
        nativeCall(NATIVE_EVENTS_NAMES.cancelRequest, requestKey)
      },
    }
    requestQueue.set(requestKey, { callback, requestInfo, ownerKey: activeRequestKey })

    nativeCall(NATIVE_EVENTS_NAMES.request, { requestKey, url, options, ownerKey: activeRequestKey })
    return requestInfo
  }
  const handleNativeResponse = ({ requestKey, error, response }) => {
    const targetRequest = requestQueue.get(requestKey)
    if (!targetRequest) return
    requestQueue.delete(requestKey)
    targetRequest.requestInfo.aborted = true
    handleCallbackResult(error == null
      ? targetRequest.callback(null, response)
      : targetRequest.callback(new Error(error), null))
  }

  const discardOwner = ownerKey => {
    activeOwners.delete(ownerKey)
    // 原生端已取消对应的 HTTP；这里只释放 JS 回调，不影响无归属或其他歌曲的工作。
    for (const [id, request] of requestQueue) {
      if (request.ownerKey !== ownerKey) continue
      request.requestInfo.aborted = true
      requestQueue.delete(id)
    }
    for (const [id, timer] of callbacks) {
      if (timer.ownerKey === ownerKey) callbacks.delete(id)
    }
  }

  // 搜索和旧歌单会用无大小/hash 的单档 128k 占位；这表示未知，不是只能播放标准音质。
  // 只修改本次传给脚本的副本，保留带真实信息的音质限制及持久化歌曲参数。
  const withoutSyntheticQuality = (musicInfo) => {
    if (!musicInfo) return musicInfo
    const meta = musicInfo.meta
    const qualitys = [
      ...(Array.isArray(meta?.qualitys) ? meta.qualitys : []),
      ...(Array.isArray(musicInfo.types) ? musicInfo.types : []),
    ]
    const qualityMaps = [meta?._qualitys ?? {}, musicInfo._types ?? {}]
    const types = [...qualitys.map(q => q?.type), ...qualityMaps.flatMap(q => Object.keys(q))]
      .filter(q => typeof q === 'string' && q.length > 0)
    const details = [...qualitys, ...qualityMaps.flatMap(q => Object.values(q))]
    const hasDetail = details.some(q => [q?.size, q?.hash]
      .some(value => value != null && String(value).trim().length > 0))
    if (!types.length || types.some(type => type !== '128k') || hasDetail) return musicInfo
    return {
      ...musicInfo,
      ...(meta ? { meta: { ...meta, qualitys: [], _qualitys: {} } } : {}),
      ...('types' in musicInfo ? { types: [] } : {}),
      ...('_types' in musicInfo ? { _types: {} } : {}),
    }
  }

  const handleRequest = ({ requestKey, data }) => {
    // console.log(data)
    if (!events.request) return nativeCall(NATIVE_EVENTS_NAMES.response, { requestKey, status: false, errorMessage: 'Request event is not defined' })
    activeOwners.add(requestKey)
    try {
      // 队列持久化使用 qs，调用时按当前脚本声明兼容 qs / qishui，内外层来源保持一致。
      let source = data.source
      const alias = source === 'qs' ? 'qishui' : source === 'qishui' ? 'qs' : null
      if (alias && !declaredSources[source] && declaredSources[alias]) source = alias
      if (!declaredSources[source]) {
        return nativeCall(NATIVE_EVENTS_NAMES.response, {
          requestKey,
          status: false,
          errorMessage: 'Source not supported: ' + source,
        })
      }
      const declaredActions = declaredSources[source]?.actions
      if (Array.isArray(declaredActions) && !declaredActions.includes(data.action)) {
        return nativeCall(NATIVE_EVENTS_NAMES.response, {
          requestKey,
          status: false,
          errorMessage: 'Action not supported: ' + data.action,
        })
      }
      let info = data.info
      if (alias) {
        info = data.action === 'musicUrl'
          ? { ...info, musicInfo: { ...info.musicInfo, source } }
          : { ...info, source }
      }
      if (data.action === 'musicUrl') {
        info = { ...info, musicInfo: withoutSyntheticQuality(info.musicInfo) }
        const meta = info.musicInfo?.meta
        const declared = declaredSources[source]?.qualitys
        const available = [...(Array.isArray(meta?.qualitys) ? meta.qualitys.map(q => q?.type) : []),
          ...Object.keys(meta?._qualitys ?? {})].filter(q => typeof q === 'string' && q.length > 0)
        if (declared?.length || available.length) {
          const allowed = declared?.length
            ? (available.length ? declared.filter(q => available.includes(q)) : declared)
            : available
          const order = supportQualitys[source]
          const preferred = order?.indexOf(info.type) ?? -1
          const type = allowed.includes(info.type) ? info.type : (preferred < 0 ? allowed[0] :
            order.slice(0, preferred).reverse().find(q => allowed.includes(q))
            ?? order.slice(preferred + 1).find(q => allowed.includes(q)) ?? allowed[0])
          if (!type) return failRequest(requestKey)
          info = { ...info, type }
        }
        if (source === 'tx' && meta) {
          // 同一份目录字段同时支持旧版平铺参数和带 meta 的接口。
          info = { ...info, musicInfo: { albumName: meta.albumName, albumId: meta.albumId, img: meta.picUrl,
            types: meta.qualitys, _types: meta._qualitys, ...info.musicInfo } }
        }
      }
      Promise.resolve(events.request.call(globalThis.lx, { source, action: data.action, info })).then(response => {
        if (!activeOwners.has(requestKey)) return
        let result
        switch (data.action) {
          case 'musicUrl':
            result = {
              source: data.source,
              action: data.action,
              data: verifyMusicUrlResponse(response, info.type),
            }
            break
          case 'lyric':
            result = {
              source: data.source,
              action: data.action,
              data: verifyLyricInfo(response),
            }
            break
          case 'pic':
            if (typeof response != 'string' || response.length > 2048 || !/^https?:/.test(response)) throw new Error('failed')
            result = {
              source: data.source,
              action: data.action,
              data: { url: response },
            }
            break
        }
        nativeCall(NATIVE_EVENTS_NAMES.response, { requestKey, status: true, result })
      }).catch(error => failRequest(requestKey, error === TRIAL_AUDIO_REJECTED))
    } catch {
      failRequest(requestKey)
    }
  }

  const jsCall = (action, data) => {
    // console.log('jsCall', action, data)
    switch (action) {
      case '__run_error__':
        if (!isInitedApi) isInitedApi = true
        return
      case '__set_timeout__':
        handleSetTimeout(data)
        return
      case 'request':
        handleRequest(data)
        return
      case 'response':
        handleNativeResponse(data)
        return
      case 'discardOwner':
        discardOwner(data)
        return
    }
    return 'unknown_action'
  }

  Object.defineProperty(globalThis, '__lx_native__', {
    enumerable: false,
    configurable: false,
    writable: false,
    value: (_key, action, data, ownerKey) => {
      if (key !== _key) return 'invalid_key'
      let payload
      try {
        if (data != null) payload = JSON.parse(data)
      } catch {
        return 'invalid_payload'
      }
      const previousRequestKey = activeRequestKey
      activeRequestKey = action === 'request' ? payload?.requestKey : ownerKey ?? undefined
      try {
        return jsCall(action, payload) ?? null
      } catch {
        // Kotlin 使用对应的请求归属结束等待，不把脚本异常或响应正文带出 JS。
        return 'dispatch_error'
      } finally {
        activeRequestKey = previousRequestKey
      }
    },
  })


  /**
   *
   * @param {*} info {
   *                    sources: {
   *                         kw: ['128k', '320k', 'flac', 'flac24bit'],
   *                         kg: ['128k', '320k', 'flac', 'flac24bit'],
   *                         tx: ['128k', '320k', 'flac', 'flac24bit'],
   *                         wy: ['128k', '320k', 'flac', 'flac24bit'],
   *                         mg: ['128k', '320k', 'flac', 'flac24bit'],
   *                     }
   *                 }
   */
  const handleInit = (info) => {
    if (!info) {
      nativeCall(NATIVE_EVENTS_NAMES.init, { info: null, status: false, errorMessage: 'Missing required parameter init info' })
      // sendMessage(NATIVE_EVENTS_NAMES.init, false, null, typeof info.message === 'string' ? info.message.substring(0, 100) : '')
      return
    }
    // if (!info.status) {
    //   nativeCall(NATIVE_EVENTS_NAMES.init, { info: null, status: false, errorMessage: 'Init failed' })
    //   // sendMessage(NATIVE_EVENTS_NAMES.init, false, null, typeof info.message === 'string' ? info.message.substring(0, 100) : '')
    //   return
    // }
    const sourceInfo = {
      sources: {},
    }
    try {
      for (const source of allSources) {
        const userSource = info.sources[source]
        if (!userSource || userSource.type !== 'music') continue
        const qualitys = supportQualitys[source]
        const actions = supportActions[source]
        sourceInfo.sources[source] = {
          type: 'music',
          actions: actions.filter(a => userSource.actions.includes(a)),
          qualitys: qualitys.filter(q => userSource.qualitys.includes(q)),
        }
      }
    } catch (error) {
      // console.log(error)
      nativeCall(NATIVE_EVENTS_NAMES.init, { info: null, status: false, errorMessage: error.message })
      return
    }
    declaredSources = sourceInfo.sources
    nativeCall(NATIVE_EVENTS_NAMES.init, { info: sourceInfo, status: true })
  }
  const handleShowUpdateAlert = (data, resolve, reject) => {
    if (!data || typeof data != 'object') return reject(new Error('parameter format error.'))
    if (typeof data.log !== 'string' || !data.log.trim()) return reject(new Error('log is required.'))
    if (
      typeof data.updateUrl !== 'string' ||
      !/^https?:\/\/[^\s$.?#].[^\s]*$/i.test(data.updateUrl) ||
      data.updateUrl.length > 1024
    ) {
      delete data.updateUrl
    }
    if (data.log.length > 1024) data.log = data.log.substring(0, 1024) + '...'
    nativeCall(NATIVE_EVENTS_NAMES.showUpdateAlert, { log: data.log, updateUrl: data.updateUrl, name })
    resolve()
  }

  const base64Alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
  const bytesToBase64 = (input) => {
    const length = Array.isArray(input) ? input.length : input.byteLength
    if (length > 1048576) throw new Error('Input too long')
    const bytes = Array.isArray(input)
      ? Uint8Array.from(input)
      : new Uint8Array(input.buffer, input.byteOffset, length)
    const parts = []
    for (let i = 0; i < length; i += 3) {
      const a = bytes[i]
      const b = bytes[i + 1] ?? 0
      const c = bytes[i + 2] ?? 0
      parts.push(base64Alphabet[a >> 2] + base64Alphabet[((a & 3) << 4) | (b >> 4)] +
        (i + 1 < length ? base64Alphabet[((b & 15) << 2) | (c >> 6)] : '=') +
        (i + 2 < length ? base64Alphabet[c & 63] : '='))
    }
    return parts.join('')
  }

  const dataToB64 = (data) => {
    if (typeof data === 'string') return nativeFuncs.utils_str2b64(data)
    else if (Array.isArray(data) || ArrayBuffer.isView(data)) return utils.buffer.bufToString(data, 'base64')
    throw new Error('data type error: ' + typeof data + ' raw data: ' + data)
  }
  const utils = {
    crypto: {
      aesEncrypt(buffer, mode, key, iv) {
        // console.log('aesEncrypt', buffer, mode, key, iv)
        switch (mode) {
          case 'aes-128-cbc':
            return utils.buffer.from(nativeFuncs.utils_aes_encrypt(dataToB64(buffer), dataToB64(key), dataToB64(iv), AES_MODE.CBC_128_PKCS7Padding), 'base64')
          case 'aes-128-ecb':
            return utils.buffer.from(nativeFuncs.utils_aes_encrypt(dataToB64(buffer), dataToB64(key), '', AES_MODE.ECB_128_NoPadding), 'base64')
          default:
            throw new Error('Binary encoding is not supported for input strings')
        }
      },
      rsaEncrypt(buffer, key) {
        // console.log('rsaEncrypt', buffer, key)
        if (typeof key !== 'string') throw new Error('Invalid RSA key')
        key = key.replace(KEY_PREFIX.publicKeyStart, '')
          .replace(KEY_PREFIX.publicKeyEnd, '')
        return utils.buffer.from(nativeFuncs.utils_rsa_encrypt(dataToB64(buffer), key, RSA_PADDING.NoPadding), 'base64')
      },
      randomBytes(size) {
        const byteArray = new Uint8Array(size)
        for (let i = 0; i < size; i++) {
          byteArray[i] = Math.floor(Math.random() * 256) // 随机生成一个字节的值（0-255）
        }
        return byteArray
      },
      md5(str) {
        if (typeof str !== 'string') throw new Error('param required a string')
        const md5 = nativeFuncs.utils_str2md5(encodeURIComponent(str))
        // console.log('md5', str, md5)
        return md5
      },
    },
    buffer: {
      from(input, encoding) {
        // console.log('buffer.from', input, encoding)
        if (typeof input === 'string') {
          switch (encoding) {
            case 'binary':
              throw new Error('Binary encoding is not supported for input strings')
            case 'base64':
              return new Uint8Array(JSON.parse(nativeFuncs.utils_b642buf(input)))
            case 'hex':
              return new Uint8Array(input.match(/.{1,2}/g).map(byte => parseInt(byte, 16)))
            default:
              return new Uint8Array(stringToBytes(input))
          }
        } else if (Array.isArray(input)) {
          return new Uint8Array(input)
        } else {
          throw new Error('Unsupported input type: ' + input + ' encoding: ' + encoding)
        }
      },
      bufToString(buf, format) {
        // console.log('buffer.bufToString', buf, format)
        if (Array.isArray(buf) || ArrayBuffer.isView(buf)) {
          switch (format) {
            case 'binary':
              // return new TextDecoder('latin1').decode(new Uint8Array(buf))
              return buf
            case 'hex':
              return new Uint8Array(buf).reduce((str, byte) => str + byte.toString(16).padStart(2, '0'), '')
            case 'base64':
              // 密文是原始字节，不能先按 UTF-8 解码；字符串仍走原有文本桥接。
              return bytesToBase64(buf)
            case 'utf8':
            case 'utf-8':
            default:
              return bytesToString(Array.from(buf))
          }
        } else {
          throw new Error('Input is not a valid buffer: ' + buf + ' format: ' + format)
        }
      },
    },
    // zlib: {
    //   inflate(buf) {
    //     return new Promise((resolve, reject) => {
    //       zlib.inflate(buf, (err, data) => {
    //         if (err) reject(new Error(err.message))
    //         else resolve(data)
    //       })
    //     })
    //   },
    //   deflate(data) {
    //     return new Promise((resolve, reject) => {
    //       zlib.deflate(data, (err, buf) => {
    //         if (err) reject(new Error(err.message))
    //         else resolve(buf)
    //       })
    //     })
    //   },
    // }),
  }

  globalThis.lx = {
    EVENT_NAMES,
    request(url, { method = 'get', timeout, headers, body, form, formData, binary }, callback) {
      let options = { headers, binary: binary === true }
      // let data
      // if (body) {
      //   data = body
      // } else if (form) {
      //   data = form
      //   // data.content_type = 'application/x-www-form-urlencoded'
      //   options.json = false
      // } else if (formData) {
      //   data = formData
      //   // data.content_type = 'multipart/form-data'
      //   options.json = false
      // }
      if (timeout && typeof timeout == 'number' && timeout > 0) options.timeout = Math.min(timeout, 60_000)

      const request = sendNativeRequest(url, { method, body, form, formData, ...options }, (err, resp) => {
        if (err) return callback(err, null, null)
        return callback(err, {
          statusCode: resp.statusCode,
          statusMessage: resp.statusMessage,
          headers: resp.headers,
          // bytes: resp.bytes,
          // raw: resp.raw,
          body: resp.body,
        }, resp.body)
      })

      return () => {
        if (!request.aborted) request.abort()
      }
    },
    send(eventName, data) {
      return new Promise((resolve, reject) => {
        if (!eventNames.includes(eventName)) return reject(new Error('The event is not supported: ' + eventName))
        switch (eventName) {
          case EVENT_NAMES.inited:
            if (isInitedApi) return reject(new Error('Script is inited'))
            isInitedApi = true
            handleInit(data)
            resolve()
            break
          case EVENT_NAMES.updateAlert:
            if (isShowedUpdateAlert) return reject(new Error('The update alert can only be called once.'))
            isShowedUpdateAlert = true
            handleShowUpdateAlert(data, resolve, reject)
            break
          default:
            reject(new Error('Unknown event name: ' + eventName))
        }
      })
    },
    on(eventName, handler) {
      if (!eventNames.includes(eventName)) return Promise.reject(new Error('The event is not supported: ' + eventName))
      switch (eventName) {
        case EVENT_NAMES.request:
          events.request = handler
          break
        default: return Promise.reject(new Error('The event is not supported: ' + eventName))
      }
      return Promise.resolve()
    },
    utils,
    currentScriptInfo: {
      name,
      description,
      version,
      author,
      homepage,
      rawScript,
    },
    version: '2.0.0',
    env: 'mobile',
  }

  globalThis.setTimeout = _setTimeout
  globalThis.clearTimeout = _clearTimeout

  const freezeObject = (obj) => {
    if (typeof obj != 'object') return
    Object.freeze(obj)
    for (const subObj of Object.values(obj)) freezeObject(subObj)
  }
  freezeObject(globalThis.lx)

  const _toString = Function.prototype.toString
  // eslint-disable-next-line no-extend-native
  Function.prototype.toString = function() {
    return Object.getOwnPropertyDescriptors(this).name.configurable
      ? _toString.apply(this)
      : `function ${this.name}() { [native code] }`
  }
  // eslint-disable-next-line no-eval
  globalThis.eval = function() {
    throw new Error('eval is not available')
  }
  const proxyFunctionConstructor = new Proxy(Function.prototype.constructor, {
    apply() {
      throw new Error('Dynamic code execution is not allowed.')
    },
    construct() {
      throw new Error('Dynamic code execution is not allowed.')
    },
  })
  // eslint-disable-next-line no-extend-native
  Object.defineProperty(Function.prototype, 'constructor', {
    value: proxyFunctionConstructor,
    writable: false,
    configurable: false,
    enumerable: false,
  })
  globalThis.Function = proxyFunctionConstructor
  // globalThis.Function = function() {
  //   throw new Error('Function is not available')
  // }

  const excludes = [
    Function.prototype.toString,
    Function.prototype.toLocaleString,
    Object.prototype.toString,
  ]
  const freezeObjectProperty = (obj, freezedObj = new Set()) => {
    if (obj == null) return
    switch (typeof obj) {
      case 'object':
      case 'function':
        if (freezedObj.has(obj)) return
        // Object.freeze(obj)
        freezedObj.add(obj)
        for (const [name, { ...config }] of Object.entries(Object.getOwnPropertyDescriptors(obj))) {
          if (!excludes.includes(config.value)) {
            if (config.writable) config.writable = false
            if (config.configurable) config.configurable = false
            Object.defineProperty(obj, name, config)
          }
          freezeObjectProperty(config.value, freezedObj)
        }
    }
  }
  freezeObjectProperty(globalThis)

  console.log('Preload finished.')
}
