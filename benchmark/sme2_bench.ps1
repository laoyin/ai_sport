# ============================================================
# SME2 A/B real-device verification script (ARMv9 real device / Dimensity 9500)
# Function: on the real device, run the same visual prompt with sme2-on / sme2-off
#           two sets of libraries respectively, comparing prefill / decode / vision speeds
# Methodology points (guarantees data credibility):
#   1. Push a real exercise screenshot, so the visual encoder actually runs (SME2 has the most obvious acceleration on visual GEMM)
#   2. Lengthen the prompt, so prefill matrix computation is large enough
#   3. First warmup (discarded), then on/off alternating runs, eliminating thermal-throttle interference
#   4. Take the average of multiple rounds as the basis
# Usage: .\sme2_bench.ps1
# Prerequisite: real device connected and USB debugging enabled (visible via adb devices)
# ============================================================
$ErrorActionPreference = "Stop"

$ROOT   = "d:\open-project\ali_ai_match\MNN\MNN"
$MODEL  = "d:\open-project\ali_ai_match\qwen3-vl-mnn"
$SME2ON = "$ROOT\build-android-arm64-4b-sme2-on"
$SME2OFF= "$ROOT\build-android-arm64-4b-sme2-off"
$IMG    = "d:\open-project\ali_ai_match\ai_sport\ai_sport_labels\album_video_auto_0ms_10031ms_20260715_000653\frames\0010_001412ms.jpg"

# Real-device directories
$DEV="/data/local/tmp/qwenbench"
$DEVMODEL="$DEV/model"
$DEVBIN="$DEV/bin"

# ---------- 1. Device check ----------
$dev = (adb devices | Select-String "device$").Line
if (-not $dev) {
    Write-Host "[Error] Real device not detected!" -ForegroundColor Red
    Write-Host "Please: 1) enable developer options + USB debugging on the phone  2) connect via data cable  3) tap 'Allow' in the popup"
    exit 1
}
Write-Host "[OK] Device detected: $dev" -ForegroundColor Green

# ---------- 2. Prepare real-device directories (keep model, clean only bin) ----------
Write-Host "`n[1/4] Preparing real-device directories ..."
adb shell "rm -rf $DEVBIN"
adb shell "mkdir -p $DEVMODEL $DEVBIN"

# ---------- 3. Push model (skip if already present) ----------
$hasModel = adb shell "test -f $DEVMODEL/llm.mnn.weight && echo yes" 2>$null
if ($hasModel -match "yes") {
    Write-Host "[2/4] Model already on real device, skipping push ..."
} else {
    Write-Host "[2/4] Pushing model to real device (about 1.4GB, please wait) ..."
    adb push "$MODEL\llm.mnn"          "$DEVMODEL/"
    adb push "$MODEL\llm.mnn.weight"   "$DEVMODEL/"
    adb push "$MODEL\llm.mnn.json"     "$DEVMODEL/"
    adb push "$MODEL\visual.mnn"       "$DEVMODEL/"
    adb push "$MODEL\visual.mnn.weight" "$DEVMODEL/"
    adb push "$MODEL\tokenizer.txt"    "$DEVMODEL/"
    adb push "$MODEL\config.json"      "$DEVMODEL/"
    adb push "$MODEL\llm_config.json"  "$DEVMODEL/"
    adb push "$MODEL\configuration.json" "$DEVMODEL/"
}

# ---------- 4. Generate test image / prompt / optimized config ----------
Write-Host "[3/4] Generating test image, prompt and optimized config ..."
adb push $IMG "$DEVMODEL/test.jpg"

$para = "请作为一名专业的体能教练，对深蹲、俯卧撑、开合跳、高抬腿等常见自重训练动作的标准姿态、常见错误、呼吸节奏与训练组数安排进行系统分析，并针对初学者给出循序渐进的每周训练计划与恢复建议。"
$prompt = "任务说明：下面是同一段训练分析要求的重复，用于构成较长的上下文。请认真阅读后给出结构化的专业回答。" + ($para * 4) + " 最后请用三点总结核心建议。"
$tmpPrompt = Join-Path $env:TEMP "bench_prompt.txt"
[System.IO.File]::WriteAllText($tmpPrompt, $prompt, [System.Text.UTF8Encoding]::new($false))
adb push $tmpPrompt "$DEVMODEL/prompt.txt"

# Optimized config: aligned with App mnn_jni.cpp runtime parameters (dynamic quantization / high performance / SME2 scheduling)
$benchConfig = @'
{
    "llm_model": "llm.mnn",
    "llm_weight": "llm.mnn.weight",
    "backend_type": "cpu",
    "thread_num": 4,
    "precision": "low",
    "memory": "low",
    "power": "high",
    "dynamic_option": 8,
    "attention_mode": 8,
    "cpu_sme2_neon_division_ratio": 41,
    "cpu_sme_core_num": 2,
    "mllm": {
        "backend_type": "cpu",
        "thread_num": 4,
        "precision": "low",
        "memory": "low"
    },
    "sampler_type": "mixed",
    "mixed_samplers": ["penalty","topK","topP","min_p","temperature"],
    "penalty": 1.2,
    "temperature": 0.7,
    "topP": 0.8,
    "topK": 20,
    "min_p": 0,
    "max_new_tokens": 16384
}
'@
$tmpConfig = Join-Path $env:TEMP "config_bench.json"
[System.IO.File]::WriteAllText($tmpConfig, $benchConfig, [System.Text.UTF8Encoding]::new($false))
adb push $tmpConfig "$DEVMODEL/config_bench.json"

# ---------- 5. Run function (returns object: .Log=logcat metrics, .PeakMb=peak memory VmHWM) ----------
# Push a monitor script to the device (avoids Windows PowerShell eating quotes in adb shell inline commands).
$monitorScript = @'
#!/system/bin/sh
cd /data/local/tmp/qwenbench/model
export LD_LIBRARY_PATH=/data/local/tmp/qwenbench/bin
/data/local/tmp/qwenbench/bin/llm_demo config_bench.json prompt.txt 256 &
pid=$!
peak=0
while [ -d "/proc/$pid" ]; do
    h=$(grep VmHWM "/proc/$pid/status" | awk '{print $2}')
    if [ -n "$h" ] && [ "$h" -gt "$peak" ]; then
        peak=$h
    fi
    sleep 0.3
done
wait $pid
echo PEAK_VMHWM_KB=$peak
'@
$tmpMonitor = Join-Path $env:TEMP "bench_monitor.sh"
[System.IO.File]::WriteAllText($tmpMonitor, $monitorScript.Replace("`r", ""), [System.Text.UTF8Encoding]::new($false))
# adb writes progress to stderr; allow it here without aborting the script
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
adb push $tmpMonitor "$DEVBIN/bench_monitor.sh" 2>&1 | Out-Null
adb shell "chmod 755 $DEVBIN/bench_monitor.sh"
$ErrorActionPreference = $prevEap

function Run-Bench($tag, $soDir) {
    $ErrorActionPreference = "Continue"
    Write-Host "`n[$tag] Pushing binaries and running (256 tokens) ..."
    adb push "$soDir\llm_demo"           "$DEVBIN/llm_demo"  2>&1 | Out-Null
    adb push "$soDir\libMNN.so"          "$DEVBIN/libMNN.so" 2>&1 | Out-Null
    adb push "$soDir\libMNN_Express.so"  "$DEVBIN/libMNN_Express.so" 2>&1 | Out-Null
    adb push "$soDir\libllm.so"          "$DEVBIN/libllm.so" 2>&1 | Out-Null
    adb shell "chmod 755 $DEVBIN/llm_demo"
    adb logcat -c
    # Run monitor script: llm_demo in background + poll /proc/<pid>/status for peak VmHWM
    $stdout = adb shell "$DEVBIN/bench_monitor.sh" 2>&1
    $peakLine = $stdout | Select-String "PEAK_VMHWM_KB=(\d+)"
    $peakMb = $null
    if ($peakLine) { $peakMb = [double]$peakLine.Matches[0].Groups[1].Value / 1024.0 }
    Write-Host ("  [mem] Peak memory (VmHWM): {0:N0} MB" -f $peakMb)
    $log = adb logcat -d 2>&1
    return [pscustomobject]@{ Log = ($log -join "`n"); PeakMb = $peakMb }
}

# ---------- 6. Warmup (discarded) + on/off alternating runs (with cooldown to suppress thermal throttling) ----------
$null = Run-Bench "warmup" $SME2OFF
Start-Sleep -Seconds 15
$onLogs = @(); $offLogs = @()
for ($r = 1; $r -le 3; $r++) {
    $onLogs  += ,(Run-Bench "sme2-on  round$r" $SME2ON)
    Start-Sleep -Seconds 12
    $offLogs += ,(Run-Bench "sme2-off round$r" $SME2OFF)
    Start-Sleep -Seconds 12
}

# ---------- 7. Parse and summarize ----------
function Get-Num($log, $key) {
    $m = $log | Select-String "$key = ([\d.]+)" | ForEach-Object { [double]$_.Matches[0].Groups[1].Value }
    if ($m) { return ($m | Select-Object -Last 1) } else { return $null }
}
function Avg($runs, $key) {
    $vals = @(); foreach ($r in $runs) { $v = Get-Num $r.Log $key; if ($v -ne $null) { $vals += $v } }
    if ($vals.Count -eq 0) { return $null }
    $s = 0; foreach ($v in $vals) { $s += $v }
    return $s / $vals.Count
}
function AvgMem($runs) {
    $vals = @($runs | ForEach-Object { $_.PeakMb } | Where-Object { $_ -ne $null })
    if ($vals.Count -eq 0) { return $null }
    $s = 0; foreach ($v in $vals) { $s += $v }
    return $s / $vals.Count
}

Write-Host "`n============================================================"
Write-Host "  SME2 A/B comparison result (average of 2 rounds each, same conditions)"
Write-Host "============================================================"
"{0,-16} {1,12} {2,12} {3,10}" -f "Metric", "sme2-off", "sme2-on", "Speedup"
foreach ($k in @("prefill speed","decode speed","vision speed")) {
    $off = Avg $offLogs $k
    $on  = Avg $onLogs  $k
    if ($off -ne $null -and $on -ne $null -and $off -gt 0) {
        $ratio = ($on / $off - 1) * 100
        "{0,-16} {1,12:N2} {2,12:N2} {3,10}" -f $k, $off, $on, ("{0:+0.0;-0.0}%" -f $ratio)
    } else {
        "{0,-16} {1,12} {2,12} {3,10}" -f $k, "$off", "$on", "-"
    }
}
$offMem = AvgMem $offLogs
$onMem  = AvgMem $onLogs
if ($offMem -ne $null -and $onMem -ne $null) {
    $memRatio = ($onMem / $offMem - 1) * 100
    "{0,-16} {1,12:N0} {2,12:N0} {3,10}" -f "peak mem (MB)", $offMem, $onMem, ("{0:+0.0;-0.0}%" -f $memRatio)
}
Write-Host "`nPer-round raw data (decode speed tok/s):"
Write-Host ("  on : " + (($onLogs  | ForEach-Object { Get-Num $_.Log "decode speed" }) -join ", "))
Write-Host ("  off: " + (($offLogs | ForEach-Object { Get-Num $_.Log "decode speed" }) -join ", "))
Write-Host "`nPer-round raw data (prefill speed tok/s):"
Write-Host ("  on : " + (($onLogs  | ForEach-Object { Get-Num $_.Log "prefill speed" }) -join ", "))
Write-Host ("  off: " + (($offLogs | ForEach-Object { Get-Num $_.Log "prefill speed" }) -join ", "))
Write-Host "`nPer-round raw data (peak memory MB):"
Write-Host ("  on : " + (($onLogs  | ForEach-Object { "{0:N0}" -f $_.PeakMb }) -join ", "))
Write-Host ("  off: " + (($offLogs | ForEach-Object { "{0:N0}" -f $_.PeakMb }) -join ", "))
Write-Host "`n[Done] Recommend taking the average of multiple runs as the report basis; higher values are better."
