/**
 * 阶段五：四类场景端到端批量验收测试脚本
 *
 * 对 tools/audio 下的四段场景 WAV 逐一：
 *   1) 解析 WAV 头，校验是否满足 16kHz / 单声道 / 16bit
 *   2) POST /api/communication/upload（multipart，字段 file + userId）
 *   3) 记录耗时、code、msg、transcript、reason、retryable，并 JSON.parse 摘要
 * 最后把结果写入 tools/test_results.json，供撰写验收报告使用。
 *
 * 运行： node d:\hearing-assist-backend\tools\batch_test.js
 * 前置： 后端已启动在 http://localhost:8080
 */
const fs = require('fs');
const path = require('path');

const API = 'http://localhost:8080/api/communication/upload';
const audioDir = path.resolve(__dirname, 'audio');
const outFile = path.resolve(__dirname, 'test_results.json');

/** 解析 44 字节（或带扩展块）的 WAV 头，返回关键格式信息 */
function parseWavHeader(buf) {
  const riff = buf.toString('ascii', 0, 4);
  const wave = buf.toString('ascii', 8, 12);
  const audioFormat = buf.readUInt16LE(20);
  const numChannels = buf.readUInt16LE(22);
  const sampleRate = buf.readUInt32LE(24);
  const byteRate = buf.readUInt32LE(28);
  const blockAlign = buf.readUInt16LE(32);
  const bitsPerSample = buf.readUInt16LE(34);

  // 遍历 chunk 找到 data 块
  let offset = 12;
  let dataSize = 0;
  while (offset + 8 <= buf.length) {
    const id = buf.toString('ascii', offset, offset + 4);
    const size = buf.readUInt32LE(offset + 4);
    if (id === 'data') {
      dataSize = size;
      break;
    }
    offset += 8 + size + (size % 2); // chunk 需按偶数字节对齐
  }
  const durationSec = byteRate > 0 ? dataSize / byteRate : 0;
  const okFormat = sampleRate === 16000 && numChannels === 1 && bitsPerSample === 16 && audioFormat === 1;
  return { riff, wave, audioFormat, numChannels, sampleRate, byteRate, blockAlign, bitsPerSample, dataSize, durationSec: +durationSec.toFixed(2), okFormat };
}

async function testOne(file) {
  const buf = fs.readFileSync(file);
  const info = parseWavHeader(buf);

  const form = new FormData();
  form.append('file', new Blob([buf], { type: 'audio/wav' }), path.basename(file));
  form.append('userId', '1');

  const t0 = Date.now();
  let httpStatus = 0;
  let resText = '';
  let netError = null;
  try {
    const res = await fetch(API, { method: 'POST', body: form });
    httpStatus = res.status;
    resText = await res.text();
  } catch (e) {
    netError = String(e && e.message ? e.message : e);
  }
  const elapsedMs = Date.now() - t0;

  let response = null;
  try { response = JSON.parse(resText); } catch { /* 非 JSON */ }

  let summary = null;
  if (response && response.data && typeof response.data.summaryJson === 'string') {
    try { summary = JSON.parse(response.data.summaryJson); } catch { /* 解析失败 */ }
  }

  return {
    file: path.basename(file),
    okFormat: info.okFormat,
    wav: info,
    httpStatus,
    netError,
    elapsedMs,
    response,
    raw: response ? undefined : resText,
    summary,
  };
}

(async () => {
  const files = fs.readdirSync(audioDir).filter((f) => f.endsWith('.wav')).sort();
  if (files.length === 0) {
    console.error('未找到音频文件：' + audioDir);
    process.exit(1);
  }
  const results = [];
  for (const f of files) {
    const r = await testOne(path.join(audioDir, f));
    results.push(r);
    console.log(`\n================ ${r.file} ================`);
    console.log(`WAV格式: ${r.wav.sampleRate}Hz ${r.wav.numChannels}ch ${r.wav.bitsPerSample}bit ` +
      `${r.wav.durationSec}s  ${r.okFormat ? '[符合16k/单声道/16bit]' : '[格式不符]'}`);
    console.log(`HTTP ${r.httpStatus}  耗时 ${r.elapsedMs}ms  ${r.netError ? '网络错误:' + r.netError : ''}`);
    if (r.response) {
      console.log(`code=${r.response.code}  msg=${r.response.msg}`);
      if (r.response.data) {
        console.log(`transcript=${JSON.stringify(r.response.data.transcript)}`);
        if (r.response.data.reason) {
          console.log(`reason=${r.response.data.reason}  retryable=${r.response.data.retryable}`);
        }
      }
    } else {
      console.log('响应原文: ' + r.raw);
    }
    if (r.summary) console.log('summaryJson=' + JSON.stringify(r.summary));
  }
  fs.writeFileSync(outFile, JSON.stringify(results, null, 2), 'utf8');
  console.log(`\n已写出结果文件: ${outFile}（共 ${results.length} 条）`);
})();