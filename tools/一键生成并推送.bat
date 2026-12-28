@echo off
chcp 65001 >nul
cd /d "%~dp0"
set PY=py -3
where py >nul 2>nul || set PY=python
%PY% -m pip install -q pillow pypinyin
echo ===== [1/4] 看图生成描述（只处理新图；没开 Ollama 会自动跳过）=====
%PY% describe_emotes.py
echo ===== [2/4] 生成索引 =====
%PY% build_emote_index.py --auto
echo ===== [3/4] 生成手机数据包 =====
%PY% make_phone_pack.py --auto
echo ===== [4/4] 推送到手机（需要数据线连接并开启 USB 调试）=====
for /f "usebackq delims=" %%i in (`%PY% -c "import config,os;print(os.path.expandvars(config.ADB))"`) do set ADB=%%i
for /f "usebackq delims=" %%i in (`%PY% -c "import config,os;print(os.path.join(config.OUT_DIR,\"emote_pack.zip\"))"`) do set PACK=%%i
if exist "%ADB%" (
  "%ADB%" push "%PACK%" /sdcard/Download/
) else (
  echo 没找到 adb，请手动把 %PACK% 拷到手机的 Download 文件夹。
)
echo.
echo 完成！在手机上打开「表情联想」，点「选择表情数据包（.zip）导入」。
pause
