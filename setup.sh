#!/usr/bin/env sh
# 解压随包的数据文件（仅网页上传版需要；git 克隆的完整版可跳过）
set -e
cd "$(dirname "$0")"

if [ -f assets/dd2.tar.gz ]; then
  tar -xzf assets/dd2.tar.gz -C assets
  rm -f assets/dd2.tar.gz
  echo "[ok] 车型库已解压到 assets/dd2"
else
  echo "[skip] assets/dd2 已存在"
fi

if [ -f vendor/opendbc.tar.gz ]; then
  tar -xzf vendor/opendbc.tar.gz -C vendor
  rm -f vendor/opendbc.tar.gz
  echo "[ok] opendbc 已解压到 vendor/opendbc"
else
  echo "[skip] vendor/opendbc 已存在"
fi
