/**
 * 生成一段 3 秒静音 WAV（16kHz/单声道/16bit），
 * 用于验证后端 ASR 的 NO_SPEECH（静音无语义）容错分支。
 * 运行： node d:\hearing-assist-backend\tools\make_silent.js
 */
const fs = require('fs');
const path = require('path');

const sr = 16000;
const sec = 3;
const dataLen = sr * 2 * sec; // 16bit = 2 bytes/sample, mono
const buf = Buffer.alloc(44 + dataLen);

buf.write('RIFF', 0, 'ascii');
buf.writeUInt32LE(36 + dataLen, 4);
buf.write('WAVE', 8, 'ascii');
buf.write('fmt ', 12, 'ascii');
buf.writeUInt32LE(16, 16);
buf.writeUInt16LE(1, 20); // PCM
buf.writeUInt16LE(1, 22); // mono
buf.writeUInt32LE(sr, 24);
buf.writeUInt32LE(sr * 2, 28); // byteRate
buf.writeUInt16LE(2, 32); // blockAlign
buf.writeUInt16LE(16, 34); // bitsPerSample
buf.write('data', 36, 'ascii');
buf.writeUInt32LE(dataLen, 40);
// 数据区保持全 0（静音）

const out = path.resolve(__dirname, 'fixtures', 'silent.wav');
fs.writeFileSync(out, buf);
console.log('已生成静音文件:', out, buf.length, '字节');