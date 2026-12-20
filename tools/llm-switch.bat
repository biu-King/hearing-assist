@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

rem ============================================================
rem  大模型接入检查 / 一键切换（Windows 入口）
rem
rem  用法：
rem    llm-switch.bat              交互式选择供应商并探测
rem    llm-switch.bat check        用当前配置探测（自动列清单逐个实测）
rem    llm-switch.bat qianfan      切到百度千帆并探测
rem    llm-switch.bat deepseek     切到 DeepSeek 并探测
rem    llm-switch.bat qwen         切到阿里通义千问并探测
rem    llm-switch.bat glm          切到智谱 GLM 并探测
rem
rem  实际逻辑在 tools/llm_probe.py（跨平台、可单测），本文件只做转发。
rem  API Key 优先取环境变量 LLM_API_KEY，没有则读取 application.yml 中的默认值。
rem ============================================================

where python >nul 2>&1
if errorlevel 1 (
  echo.
  echo   [x] 未找到 python 命令。
  echo       请安装 Python 3 并加入 PATH，或直接手动修改：
  echo       hearing-assist-backend-system\src\main\resources\application.yml
  echo       中的 baidu.llm 段（api-key / model / base-url 三项）。
  echo.
  exit /b 1
)

python "%~dp0llm_probe.py" %*
set "RC=%ERRORLEVEL%"
echo.
pause
exit /b %RC%
