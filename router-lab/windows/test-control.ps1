$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$jdk = Join-Path $env:ProgramFiles 'Java\jdk-27.0.1.0.3\bin'
$source = '..\..\android\app\src\main\java\win\freecushion\meshnative'
$classes = @('MeshRoundTrip.java','MeshInvitation.java','NativeWire.java','NativeKeys.java') | ForEach-Object { Join-Path $source $_ }
New-Item -ItemType Directory -Path 'build\classes' -Force | Out-Null
& (Join-Path $jdk 'javac.exe') -d 'build\classes' @classes 'RouterControl.java'
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
& (Join-Path $jdk 'java.exe') -cp 'build\classes' win.freecushion.meshnative.RouterControl --self-test
if ($LASTEXITCODE -ne 0) { throw 'Control test failed' }
