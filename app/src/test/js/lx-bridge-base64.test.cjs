const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

const preload = fs.readFileSync(path.join(__dirname, '../../main/assets/script/user-api-preload.js'), 'utf8')

function setup() {
  const cryptoCalls = []
  const ctx = vm.createContext({
    console: { log() {} },
    __lx_native_call__() {},
    __lx_native_call__set_timeout() {},
    __lx_native_call__utils_str2b64: text => Buffer.from(text, 'utf8').toString('base64'),
    __lx_native_call__utils_b642buf: value => JSON.stringify([...Buffer.from(value, 'base64')]),
    __lx_native_call__utils_str2md5() {},
    __lx_native_call__utils_aes_encrypt(...args) { cryptoCalls.push(args); return args[0] },
    __lx_native_call__utils_rsa_encrypt(...args) { cryptoCalls.push(args); return args[0] },
  })
  vm.runInContext(preload, ctx)
  vm.runInContext("lx_setup('test', 'id', '测试', '', '1', '', '', '')", ctx)
  return { run: expression => vm.runInContext(expression, ctx), cryptoCalls }
}

test('Base64 保留原始字节及单字节、双字节填充', () => {
  const { run } = setup()
  for (const bytes of [[], [255], [0, 128], [0, 128, 255], [228, 184, 173], Array.from({ length: 256 }, (_, i) => i)]) {
    const encoded = run(`lx.utils.buffer.bufToString(${JSON.stringify(bytes)}, 'base64')`)
    assert.equal(encoded, Buffer.from(bytes).toString('base64'))
    assert.deepEqual([...run(`lx.utils.buffer.from(${JSON.stringify(encoded)}, 'base64')`)], bytes)
  }
})

test('只编码视图范围，不改变文本解码及长度限制', () => {
  const { run } = setup()
  assert.equal(run("lx.utils.buffer.bufToString(new Uint8Array([7, 0, 128, 255, 9]).subarray(1, 4), 'base64')"), 'AID/')
  assert.equal(run("lx.utils.buffer.bufToString(new DataView(new Uint8Array([7, 0, 128, 255, 9]).buffer, 1, 3), 'base64')"), 'AID/')
  assert.equal(run("lx.utils.buffer.bufToString([228, 184, 173], 'utf8')"), '中')
  assert.throws(() => run("lx.utils.buffer.bufToString(new Uint8Array(1048577), 'base64')"), /Input too long/)
})

test('加密桥接分别传递原始字节和 UTF-8 文本', () => {
  const { run, cryptoCalls } = setup()
  assert.deepEqual([...run("lx.utils.crypto.aesEncrypt(new Uint8Array([0, 128, 255]), 'aes-128-cbc', '中文', [255])")], [0, 128, 255])
  assert.deepEqual(cryptoCalls[0].slice(0, 3), ['AID/', Buffer.from('中文').toString('base64'), '/w=='])
  assert.deepEqual([...run("lx.utils.crypto.rsaEncrypt([255], 'test-key')")], [255])
  assert.equal(cryptoCalls[1][0], '/w==')
})
