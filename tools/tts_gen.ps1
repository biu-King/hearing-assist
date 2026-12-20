# 阶段五：用 Windows 内置 SAPI（离线）合成四段场景音频
# 输出统一为 16kHz / 单声道 / 16bit PCM WAV，可直接对接后端 ASR
# 用法： powershell -ExecutionPolicy Bypass -File d:\hearing-assist-backend\tools\tts_gen.ps1

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech

$outDir = 'd:\hearing-assist-backend\tools\audio'
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Force -Path $outDir | Out-Null }

# 四个场景：键 = 文件名，值 = 对方（健听人）说的话
$scenarios = [ordered]@{
  'scenario1_medical'   = '你这个头晕要先去二楼抽个血，下午三点到我这儿拿结果。期间别吃油腻的，多喝水休息。'
  'scenario2_shopping'  = '这件外套现在打七折，一百六十八块。您要是办张会员卡还能再减二十，尺码只有这个中号了。'
  'scenario3_traffic'   = '你坐三号线到人民广场站下车，从B出口出来往右走两百米，看到一个邮局就到了，大概十五分钟。'
  'scenario4_government'= '您这个业务要本人带身份证办理，今天下午四点前都可以，超过四点就得明天早上九点再来。要不要我先给您取个号？'
}

# 强制 16kHz / 16bit / 单声道
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(
  16000,
  [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,
  [System.Speech.AudioFormat.AudioChannel]::Mono)

foreach ($name in $scenarios.Keys) {
  $text = $scenarios[$name]
  $path = Join-Path $outDir "$name.wav"

  $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
  $synth.SelectVoice('Microsoft Huihui Desktop')
  # 语速稍慢，贴近真人交流
  $synth.Rate = -1
  $synth.SetOutputToWaveFile($path, $fmt)
  $synth.Speak($text)
  $synth.SetOutputToNull()
  $synth.Dispose()

  $fi = Get-Item $path
  Write-Output ("生成: {0}  ({1} 字节)" -f $fi.FullName, $fi.Length)
}

Write-Output '全部完成'