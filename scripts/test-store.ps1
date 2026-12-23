# Only run in a disposable GitHub-hosted Windows VM. Never provision test trust on a user's PC.
$ErrorActionPreference='Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'This test needs a disposable GitHub-hosted Windows runner.'
}
$name='Lumen.DesktopSmoke'
if (Get-AppxPackage -Name $name) { throw 'Unexpected existing test package' }
$sdk=Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Windows Kits\10\bin'
$tool=Get-ChildItem "$sdk\*\x64\signtool.exe" | Sort-Object FullName -Descending | Select-Object -First 1
$cert=New-SelfSignedCertificate -Type CodeSigningCert -Subject 'CN=Lumen Desktop Smoke Test' -KeyExportPolicy NonExportable -CertStoreLocation Cert:\CurrentUser\My
$thumb=$cert.Thumbprint
try {
    $public=Export-Certificate -Cert $cert -FilePath "$env:RUNNER_TEMP\LumenSmoke.cer"
    Import-Certificate -FilePath $public.FullName -CertStoreLocation Cert:\LocalMachine\TrustedPeople | Out-Null
    $family=$null
    foreach ($v in '1.0.1.0','1.0.2.0') {
        $file=(Resolve-Path "dist/store/$name-$v-x64.msix").Path
        & $tool.FullName sign /fd SHA256 /sha1 $thumb $file
        if ($LASTEXITCODE) {throw 'Signing failed'}
        Add-AppxPackage -Path $file
        $pkg=Get-AppxPackage -Name $name
        if (!$pkg -or $pkg.Version -ne $v) {throw "Install failed $v"}
        $state=Join-Path $env:LOCALAPPDATA "Packages\$($pkg.PackageFamilyName)\LocalState"
        $config=Join-Path $state 'config.json'
        if (!$family) {
            $family=$pkg.PackageFamilyName
            New-Item -Type Directory -Force $state | Out-Null
            [IO.File]::WriteAllText($config,'{"privacyVersion":1,"opacityPercent":87,"hotkey":"CTRL+ALT+SPACE","enableClipboardHistory":false}')
            $hash=(Get-FileHash -LiteralPath $config).Hash
        } elseif ($family -ne $pkg.PackageFamilyName -or $hash -ne (Get-FileHash -LiteralPath $config).Hash) {
            throw 'Package family or user settings changed during update'
        }
        $cfg=Join-Path $pkg.InstallLocation 'app\Lumen.cfg'
        if (!(Select-String -LiteralPath $cfg -SimpleMatch 'java-options=-Dlumen.store=true')) {throw 'Missing Store mode'}
        Write-Host "PASS installed $v with preserved settings"
    }
    $older=(Resolve-Path "dist/store/$name-1.0.1.0-x64.msix").Path
    try { Add-AppxPackage -Path $older } catch { Write-Host 'Older package rejected' }
    if ((Get-AppxPackage -Name $name).Version -ne '1.0.2.0' -or $hash -ne (Get-FileHash $config).Hash) {
        throw 'Rollback or settings change detected'
    }
} finally {
    Get-AppxPackage -Name $name | Remove-AppxPackage
    if ($thumb -match '^[A-F0-9]{40}$') {
        Remove-Item -LiteralPath "Cert:\LocalMachine\TrustedPeople\$thumb" -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath "Cert:\CurrentUser\My\$thumb" -DeleteKey -ErrorAction SilentlyContinue
    }
}
if (Get-AppxPackage -Name $name) {throw 'Uninstall failed'}
Write-Host 'PASS removed test package'
