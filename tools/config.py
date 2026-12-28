# -*- coding: utf-8 -*-
"""
所有脚本共用的设置。第一次使用时，按你的电脑改这里就行。
"""

# 你的表情图片放在哪个文件夹（里面可以有任意子文件夹）
EMOTE_DIR = r"D:\MyEmotes"

# 生成的手机数据包放在哪里
OUT_DIR = r"D:\MyEmotes_phone"

# 看图模型（需要先安装 Ollama 并下载模型）。显存小的电脑用 4b，大的可以用 8b / 32b。
# 一定要用 instruct 版本。
VISION_MODEL = "qwen3-vl:4b-instruct"

# Android SDK 里 adb.exe 的位置（用来把数据包推送到手机；没有也可以手动拷贝）
ADB = r"C:\Users\%USERNAME%\AppData\Local\Android\Sdk\platform-tools\adb.exe"
