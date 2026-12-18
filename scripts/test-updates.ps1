param([Parameter(Mandatory)][string]$Image, [Parameter(Mandatory)][string]$Installer, [switch]$Live)
$ErrorActionPreference = 'Stop'
$app = (Resolve-Path $Image).Path
javac -encoding UTF-8 -cp "$app/app/*" -d target/update-test scripts/UpdateSmoke.java scripts/SignManifest.java
if ($LASTEXITCODE) { throw 'Update harness compilation failed' }
& "$app/runtime/bin/java.exe" "-Dlive=$($Live.IsPresent)" -cp "target/update-test;$app/app/*" dev.lumen.release.UpdateSmoke $Installer
if ($LASTEXITCODE) { throw 'Update tests failed' }
