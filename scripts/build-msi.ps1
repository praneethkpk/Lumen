# WiX 3 runs entirely from a pinned build cache. No system installer required.
param(
    [Parameter(Mandatory)][string]$Image,
    [Parameter(Mandatory)][string]$Output,
    [Parameter(Mandatory)][version]$Version,
    [Guid]$TestId = [Guid]::Empty
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$tools = Join-Path $root '.cache/wix3141/tools'
if (!(Test-Path "$tools/candle.exe")) {
    $package = Join-Path $root '.cache/wix.3.14.1.nupkg'
    New-Item -ItemType Directory -Force "$root/.cache" | Out-Null
    if (!(Test-Path $package)) {
        Invoke-WebRequest https://api.nuget.org/v3-flatcontainer/wix/3.14.1/wix.3.14.1.nupkg -OutFile $package
    }
    if ((Get-FileHash $package).Hash -ne '15D50463C73DCE31FBEA5440AC33AF47E92D54D4188166D207E9E39577B8FE0F') {
        throw 'WiX package hash mismatch'
    }
    [IO.Compression.ZipFile]::ExtractToDirectory($package, "$root/.cache/wix3141")
}
$source = (Resolve-Path $Image).Path
$destination = [IO.Path]::GetFullPath($Output, (Get-Location).Path)
$work = Join-Path $root ('target/msi-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $work,(Split-Path $destination) | Out-Null
$name = 'Lumen Desktop'
$folder = 'LumenDesktop'
$upgrade = '1ffb681d-8213-4ec0-abfe-0648c718737d'
$links = @"
<Directory Id="ProgramMenuFolder">
  <Component Id="Menu" Guid="7231fc44-32a8-4cf0-8856-a26593ba62e6">
    <Shortcut Id="OpenLumen" Name="Lumen Desktop" Target="[INSTALLDIR]Lumen.exe" WorkingDirectory="INSTALLDIR"/>
    <RegistryValue Root="HKCU" Key="Software\LumenDesktop" Name="Shortcut" Type="integer" Value="1" KeyPath="yes"/>
  </Component>
</Directory>
<Directory Id="StartupFolder">
  <Component Id="LoginCleanup" Guid="82d1c420-e8b9-435f-9b7b-6e56f03ab480">
    <RemoveFile Id="Login" Property="LoginPath" Name="LumenDesktop.lnk" On="uninstall"/>
    <RemoveFile Id="Paused" Property="LoginPath" Name="LumenDesktop.lnk.disabled" On="uninstall"/>
    <RegistryValue Root="HKCU" Key="Software\LumenDesktop" Name="Login" Type="integer" Value="1" KeyPath="yes"/>

  </Component>
</Directory>
"@
$cleanup = '<SetProperty Id="LoginPath" Value="[StartupFolder]" Before="RemoveFiles" Sequence="execute">REMOVE="ALL" AND NOT UPGRADINGPRODUCTCODE</SetProperty>'
$refs = '<ComponentRef Id="Menu"/><ComponentRef Id="LoginCleanup"/>'
if ($TestId -ne [guid]::Empty) {
    $upgrade = $TestId.ToString()
    $name = "Lumen Test $upgrade"
    $folder = 'LumenTest-' + $TestId.ToString('N')
     $cleanup = $links = $refs = ''
}
function Escape-Xml([string]$Value) { [Security.SecurityElement]::Escape($Value) }
$ids = [Collections.Generic.List[string]]::new()
function Get-DirectoryXml([string]$Dir) {
    $result = [Text.StringBuilder]::new()
    $id = 'C' + [guid]::NewGuid().ToString('N')
    $ids.Add($id)
    [void]$result.Append('<Component Id="' + $id + '" Guid="' + [guid]::NewGuid() + '" Win64="yes">')
    [void]$result.Append('<RegistryValue Root="HKCU" Key="Software\' + $folder + '" Name="' + $id + '" Type="integer" Value="1" KeyPath="yes"/>')
    foreach ($file in Get-ChildItem -LiteralPath $Dir -File -Force) {
        [void]$result.Append('<File Id="F' + [guid]::NewGuid().ToString('N') + '" Source="' + (Escape-Xml $file.FullName) + '"/>')
    }
    [void]$result.Append('<RemoveFolder Id="R' + $id + '" On="uninstall"/></Component>')
    foreach ($sub in Get-ChildItem -LiteralPath $Dir -Directory -Force) {
        [void]$result.Append('<Directory Id="D' + [guid]::NewGuid().ToString('N') + '" Name="' + (Escape-Xml $sub.Name) + '">')
        [void]$result.Append((Get-DirectoryXml $sub.FullName))
        [void]$result.Append('</Directory>')
    }
    $result.ToString()
}
$tree = Get-DirectoryXml $source
foreach ($id in $ids) { $refs += '<ComponentRef Id="' + $id + '"/>' }
$license = (Get-Content "$root/LICENSE" -Raw).Replace('\','\\').Replace('{','\{').Replace('}','\}') -replace '\r?\n','\par '
[IO.File]::WriteAllText("$work/license.rtf",'{\rtf1\ansi\fs19 '+$license+'}')
@"
<Wix xmlns="http://schemas.microsoft.com/wix/2006/wi">
<Product Id="*" UpgradeCode="$upgrade" Language="1033" Name="$name" Version="$Version" Manufacturer="Lumen contributors">
  <Package InstallerVersion="500" Platform="x64" Compressed="yes" InstallScope="perUser" InstallPrivileges="limited"/>
  <MajorUpgrade Schedule="afterInstallInitialize" DowngradeErrorMessage="A newer version of Lumen is installed."/>
  <MediaTemplate EmbedCab="yes" CompressionLevel="medium"/>
  <Icon Id="Lumen.ico" SourceFile="$(Escape-Xml "$source/Lumen.exe")"/>
  <Property Id="ARPPRODUCTICON" Value="Lumen.ico"/>
  $cleanup
  <Property Id="MSIRESTARTMANAGERCONTROL" Value="Disable"/>
  <Directory Id="TARGETDIR" Name="SourceDir">
    <Directory Id="LocalAppDataFolder">
        <Directory Id="INSTALLDIR" Name="$folder">$tree</Directory>
    </Directory>
    $links
  </Directory>
  <Feature Id="Complete" Title="Lumen" Level="1">$refs</Feature>
  <UIRef Id="WixUI_Minimal"/>
  <WixVariable Id="WixUILicenseRtf" Value="$(Escape-Xml "$work/license.rtf")"/>
</Product>
</Wix>
"@ | Set-Content "$work/Lumen.wxs" -Encoding utf8
& "$tools/candle.exe" -nologo -arch x64 -out "$work/Lumen.wixobj" "$work/Lumen.wxs"
if ($LASTEXITCODE) { throw 'WiX compilation failed' }
& "$tools/light.exe" -nologo -ext "$tools/WixUIExtension.dll" -spdb -sice:ICE91 -out $destination "$work/Lumen.wixobj"
if ($LASTEXITCODE) { throw 'WiX linking failed' }
