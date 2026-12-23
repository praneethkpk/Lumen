param([Parameter(Mandatory)][string]$Image, [switch]$FromClasses)
$ErrorActionPreference='Stop'
$original=$env:LOCALAPPDATA
$cp="target/beta-check;$Image/app/*"
if($FromClasses){$cp="target/classes;$cp"}
javac -encoding UTF-8 -cp $cp -d target/beta-check scripts/BetaUpdateSmoke.java
if($LASTEXITCODE){throw 'Compile failed'}
try {
    foreach($case in 'success','tamper','rollback'){
        $root=Join-Path $PWD ('target\beta test '+[guid]::NewGuid())
        New-Item -ItemType Directory -Path $root | Out-Null
        $env:LOCALAPPDATA=$root
        $app=Join-Path $root 'Programs\Lumen'
        $job=Start-Process "$Image/runtime/bin/java.exe" -ArgumentList @('-cp',('"' + $cp + '"'),'dev.lumen.release.BetaUpdateSmoke',('"' + $root + '"'),$case) -WindowStyle Hidden -PassThru -RedirectStandardOutput "$root/helper.txt" -RedirectStandardError "$root/errors.txt"
        $lock=$null
        try {
            if($case -eq 'rollback'){
                for($i=0;$i -lt 100 -and !$job.HasExited -and !(Test-Path "$root/lock-request");$i++){Start-Sleep -Milliseconds 100}
                $lock=[IO.File]::OpenRead("$app/runtime/bin/java.exe")
                New-Item -ItemType File "$root/locked" | Out-Null
            }
            if(!$job.WaitForExit(20000) -or $job.ExitCode){Get-Content "$root/errors.txt";throw 'Fixture failed'}
            $job.WaitForExit()
            $helper=Get-Process -Id ([int](Get-Content "$root/helper.txt" -Tail 1)) -ErrorAction SilentlyContinue
            if($helper -and !$helper.WaitForExit(30000)){throw 'Helper timeout'}
        } finally {if($lock){$lock.Dispose()}}
        $expected=if($case -eq 'success'){'new'}else{'old'}
        $log=Get-Content "$root/install.log" -Raw
        if((Get-Content "$app/app/Lumen.cfg") -ne $expected -or (Get-Content "$app/runtime/bin/java.exe") -ne $expected -or
            !(Test-Path "$app/Lumen.exe") -or (Get-Content "$app/keep.txt") -ne 'keep' -or
            ($case -eq 'success' -and $log -notmatch 'Update installed') -or
            ($case -eq 'tamper' -and $log -notmatch 'Package changed') -or
            ($case -eq 'rollback' -and $log -notmatch 'Move-Item')){
            throw "$case failed $root $log"
        }
        foreach($name in 'config.json','updates/config-before-update.json'){
            if((Get-Content "$root/Lumen/$name" -Raw | ConvertFrom-Json).opacityPercent -ne 87){throw 'Settings lost'}
        }
        "PASS $case"
    }
} finally {$env:LOCALAPPDATA=$original}
