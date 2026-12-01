# 解压随包的数据文件（仅网页上传版需要）
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path 'assets\dd2.tar.gz') {
    tar -xzf 'assets\dd2.tar.gz' -C 'assets'
    Remove-Item 'assets\dd2.tar.gz'
    Write-Host '[ok] 车型库已解压到 assets/dd2'
} else {
    Write-Host '[skip] assets/dd2 已存在'
}

if (Test-Path 'vendor\opendbc.tar.gz') {
    tar -xzf 'vendor\opendbc.tar.gz' -C 'vendor'
    Remove-Item 'vendor\opendbc.tar.gz'
    Write-Host '[ok] opendbc 已解压到 vendor/opendbc'
} else {
    Write-Host '[skip] vendor/opendbc 已存在'
}
