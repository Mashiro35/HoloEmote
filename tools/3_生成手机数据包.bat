@echo off
chcp 65001 >nul
cd /d "%~dp0"
set PY=py -3
where py >nul 2>nul || set PY=python
%PY% -m pip install -q pillow pypinyin
%PY% make_phone_pack.py
pause
