@echo off
setlocal
cd /d "%~dp0"
if not defined VCToolsInstallDir call "%ProgramFiles(x86)%\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 exit /b 1
if not exist build mkdir build
cl /nologo /EHsc /std:c++17 /W4 /DUNICODE /D_UNICODE private_ap_retained.cpp /Fo:build\private_ap_retained.obj /Fe:build\private_ap_retained.exe /link windowsapp.lib bcrypt.lib
exit /b %errorlevel%
