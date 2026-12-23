# Executed from the installed JAR. Only the packaged image is replaced.
$ErrorActionPreference = 'Stop'
$root = $env:LUMEN_HOME
$file = $env:LUMEN_FILE
$exe = Join-Path $root 'Lumen.exe'
$parent = Get-Process -Id $env:LUMEN_PARENT -ErrorAction SilentlyContinue
if ($parent -and !$parent.WaitForExit(60000)) { throw 'Lumen is still running' }
$restart = $true
try {
    # The native launcher can outlive the JVM briefly.
    for ($i=0; $i -lt 50; $i++) {
        $active = Get-Process Lumen -ErrorAction SilentlyContinue | Where-Object Path -eq $exe
        if (!$active) { break }
        Start-Sleep -Milliseconds 200
    }
    if ($active) { $restart = $false; throw 'Another instance is running' }
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $env:LUMEN_HASH) {
        throw 'Package changed after verification'
    }
    if ($env:LUMEN_FORMAT -eq 'msi') {
        $msi = Join-Path $env:SystemRoot 'System32\msiexec.exe'
        $argsLine = '/i ' + [char]34 + $file + [char]34 + ' /norestart'
        $result = Start-Process -FilePath $msi -ArgumentList $argsLine -PassThru -Wait
        if ($result.ExitCode -eq 3010) { $restart = $false }
        elseif ($result.ExitCode -ne 0) { throw 'Windows Installer cancelled or failed' }
    } elseif ($env:LUMEN_FORMAT -eq 'zip') {
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $work = Join-Path $root ('.update-' + [guid]::NewGuid().ToString('N'))
        $next = Join-Path $work 'Lumen'
        $backup = Join-Path $work 'previous'
        $parts = @('app','runtime','Lumen.exe')
        [IO.Compression.ZipFile]::ExtractToDirectory($file,$work)
        foreach ($part in 'app\Lumen.cfg','runtime\bin\java.exe','Lumen.exe') {
            if (![IO.File]::Exists((Join-Path $next $part))) { throw 'Incomplete app image' }
        }
        [IO.Directory]::CreateDirectory($backup) | Out-Null
        $moved = @()
        $placed = @()
        try {
            foreach ($part in $parts) {
                Move-Item -LiteralPath (Join-Path $root $part) -Destination $backup
                $moved += $part
                Move-Item -LiteralPath (Join-Path $next $part) -Destination $root
                $placed += $part
            }
        } catch {
            foreach ($part in $placed) { Move-Item -LiteralPath (Join-Path $root $part) -Destination $next }
            foreach ($part in $moved) { Move-Item -LiteralPath (Join-Path $backup $part) -Destination $root }
            throw
        }
        # Retain the previous image for manual recovery.
        Write-Output ('Previous image: ' + $backup)
    } else { throw 'Unexpected package format' }
    Write-Output 'Update installed'
} finally {
    if ($restart -and [IO.File]::Exists($exe)) {
        Start-Process -FilePath $exe -WorkingDirectory $root -WindowStyle Hidden
    }
}
