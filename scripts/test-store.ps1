# Only run in a disposable GitHub-hosted Windows VM. Never provision test trust on a user's PC.
$ErrorActionPreference='Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'This test needs a disposable GitHub-hosted Windows runner.'
}
# Activate by package identity, as Start does. A direct EXE invocation would not test registration.
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

public static class StoreActivation {
    [ComImport, Guid("2e941141-7f97-4756-ba1d-9decde894a3d"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IApplicationActivationManager {
        void ActivateApplication([MarshalAs(UnmanagedType.LPWStr)] string id,
            [MarshalAs(UnmanagedType.LPWStr)] string args, uint options, out uint pid);
    }
    public static uint Launch(string id) {
        var type = Type.GetTypeFromCLSID(new Guid("45BA127D-10A8-46EA-8AB7-56EA9078943C"));
        var activation = (IApplicationActivationManager)Activator.CreateInstance(type);
        uint pid;
        activation.ActivateApplication(id, null, 0, out pid);
        return pid;
    }
}
'@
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
        $log=Join-Path $state 'lumen.log'
        if(Test-Path $log){Rename-Item -LiteralPath $log -NewName "previous-$v.log"}
        $activation=[StoreActivation]::Launch("$family!Lumen")
        try {
            for($i=0; $i -lt 60; $i++){
                Start-Sleep -Milliseconds 500
                if((Test-Path $log) -and (Select-String -LiteralPath $log -SimpleMatch '[self-test]')){break}
            }
            $line=Select-String -LiteralPath $log -SimpleMatch '[self-test]' | Select-Object -Last 1
            if(!$line -or $line.Line -notmatch 'overlay=true' -or $line.Line -notmatch 'index=[0-9]') {
                throw "Missing overlay or index after activation $activation"
            }
            Write-Host $line.Line
            if ($line.Line -notmatch '(?i)hotkey=ctrl\s*\+\s*alt\s*\+\s*space') {throw 'Saved hotkey did not load'}
        } finally {
            Get-Process -Name Lumen -ErrorAction SilentlyContinue |
                Where-Object Path -eq (Join-Path $pkg.InstallLocation 'Lumen.exe') |
                Stop-Process -Force -ErrorAction SilentlyContinue
            Start-Sleep -Seconds 2
        }
        if ((Get-Content $config -Raw | ConvertFrom-Json).opacityPercent -ne 87) {throw 'Preference was reset'}
        $hash=(Get-FileHash $config).Hash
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
