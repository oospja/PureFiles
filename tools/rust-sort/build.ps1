$out = Join-Path $PSScriptRoot "../../app/build/rustTest/arm64-v8a"
New-Item -ItemType Directory -Force $out | Out-Null
& "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" -d pull /apex/com.android.runtime/lib64/bionic/libc.so "$out/../../libc.so"
if ($LASTEXITCODE) { throw "Cannot read device libc" }
rustc "$PSScriptRoot/sort.rs" --edition=2021 --target aarch64-linux-android --crate-type cdylib -O -C panic=abort -C linker=rust-lld -C linker-flavor=ld.lld -C link-arg=-z -C link-arg=max-page-size=16384 -C link-arg=-soname=libpfsort.so -C "link-arg=$out/../../libc.so" -C link-arg=--no-undefined -o "$out/libpfsort.so"
if ($LASTEXITCODE) { throw "rustc failed" }
