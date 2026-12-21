param([Parameter(Mandatory)][string]$Image, [string]$PreviousImage = $Image)
$ErrorActionPreference='Stop'
$id=[guid]::NewGuid()
$base=Join-Path $env:LOCALAPPDATA ('LumenTest-'+$id.ToString('N'))
if(Test-Path -LiteralPath $base){throw 'path exists'}
$test=Join-Path $PWD ('target/msi-test-'+$id)
New-Item -ItemType Directory -Path $test|Out-Null
function Invoke-TestMsi([string]$action,[string]$file,[string]$step){
    $p=Start-Process -FilePath "$env:SystemRoot/System32/msiexec.exe" -ArgumentList "$action `"$file`" /qn /norestart /L*v `"$test\$step.log`"" -WindowStyle Hidden -PassThru -Wait
    "$step exit $($p.ExitCode)"
    return $p.ExitCode
}
foreach($v in '0.3.2','0.4.1'){
    $payload = if ($v -eq "0.3.2") { $PreviousImage } else { $Image }
    & ./scripts/build-msi.ps1 -Image $payload -Output "$test\$v.msi" -Version $v -TestId $id
}
$installed=$null
try{
    foreach($v in '0.3.2','0.4.1'){
        $code=Invoke-TestMsi '/i' "$test\$v.msi" $v
        $code
        if($code[-1] -ne 0){throw "Install failed $test"}
        $installed="$test\$v.msi"
        if(!(Test-Path "$base/Lumen.exe")){throw "Image missing $base"}
    }
    if ((Get-FileHash "$base/app/Lumen.cfg").Hash -ne (Get-FileHash "$Image/app/Lumen.cfg").Hash) { throw 'Beta payload mismatch' }
    $code=Invoke-TestMsi '/i' "$test\0.3.2.msi" 'downgrade'
    $code
    if (!(Select-String -Path "$test/downgrade.log" -SimpleMatch 'A newer version of Lumen is installed.')) {throw 'Downgrade reason missing'}
    if($code[-1] -ne 1603){throw 'Expected downgrade rejection'}
}finally{
    if($installed){$code=Invoke-TestMsi '/x' $installed 'uninstall';$code;if($code[-1] -ne 0 -or (Test-Path $base)){throw 'Uninstall failed'}}
}
