param([string]$Cache,[string]$Stage,[string]$Aapt2)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
New-Item -Type Directory -Force $Cache,$Stage | Out-Null
$jars=@();$resources=@();$packages=@();$lock=Get-Content -LiteralPath "$PSScriptRoot/media3-lock.json" -Raw | ConvertFrom-Json
foreach($item in $lock){
  $url=[Uri]$item.url;$name=[IO.Path]::GetFileName($url.AbsolutePath)
  if($url.Scheme -ne 'https' -or $url.Host -notin @('dl.google.com','repo.maven.apache.org') -or $name -notmatch '^[a-zA-Z0-9._-]+\.(aar|jar)$'){throw "Invalid media dependency: $url"}
  $file=Join-Path $Cache $name
  if(!(Test-Path -LiteralPath $file) -or (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $item.sha256){
    $partial="$file.part"; & curl.exe -fsSL --retry 2 --connect-timeout 12 --max-time 90 -o $partial $item.url
    if($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath $partial -Algorithm SHA256).Hash -ne $item.sha256){throw "Download or checksum failed: $name"}
    Move-Item -LiteralPath $partial -Destination $file -Force
  }
  if($name.EndsWith('.jar')){$jars+=$file;continue}
  $module=Join-Path $Stage ([IO.Path]::GetFileNameWithoutExtension($name));New-Item -Type Directory -Force $module|Out-Null
  $aar=[IO.Compression.ZipFile]::OpenRead($file)
  try{
    foreach($entry in $aar.Entries){
      if($entry.FullName -eq 'classes.jar' -or $entry.FullName -eq 'AndroidManifest.xml' -or $entry.FullName -match '^res/[a-zA-Z0-9_-]+/[a-zA-Z0-9_.-]+$'){
        $dest=Join-Path $module $entry.FullName;New-Item -Type Directory -Force (Split-Path $dest)|Out-Null
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$dest,$true)
      }
    }
  }finally{$aar.Dispose()}
  $jars+=Join-Path $module 'classes.jar'
  if(Test-Path -LiteralPath "$module/res"){
    [xml]$manifest=Get-Content -LiteralPath "$module/AndroidManifest.xml" -Raw
    $packages+=$manifest.manifest.package;$compiled=Join-Path $module 'res.zip'
    & $Aapt2 compile --dir "$module/res" -o $compiled
    if($LASTEXITCODE -ne 0){throw "AAPT2 could not compile $name"}
    $resources+=$compiled
  }
}
[pscustomobject]@{Jars=$jars;Resources=$resources;Packages=$packages}
