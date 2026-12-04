param(
  [string]$Sdk = $(if($env:ANDROID_HOME){$env:ANDROID_HOME}else{$env:ANDROID_SDK_ROOT}),
  [string]$PlatformJar, [string]$BuildTools, [string]$D8Jar, [string]$Aapt2,
  [string]$Jdk=$env:JAVA_HOME, [switch]$Release
)
$ErrorActionPreference='Stop'
function Run([string]$exe, [string[]]$argv){ & $exe @argv; if($LASTEXITCODE -ne 0){throw "构建失败：$exe ($LASTEXITCODE)"} }
$root=(Resolve-Path "$PSScriptRoot/..").Path
if((!$PlatformJar -or !$BuildTools) -and !$Sdk){throw '请设置 ANDROID_HOME 或提供 -PlatformJar 与 -BuildTools'}
if(!$PlatformJar){$p=Get-ChildItem "$Sdk/platforms" -Directory | Where-Object {$_.Name -match '^android-\d+$' -and [int]($_.Name.Substring(8)) -ge 34} | Sort-Object {[int]($_.Name.Substring(8))} -Descending |Select-Object -First 1;$PlatformJar=Join-Path $p.FullName 'android.jar'}
if(!$BuildTools){$bt=Get-ChildItem "$Sdk/build-tools" -Directory|Where-Object {$_.Name -match '^\d+\.\d+\.\d+$'}|Sort-Object {[version]$_.Name} -Descending|Select-Object -First 1;$BuildTools=$bt.FullName}
if(!$D8Jar){$D8Jar=Join-Path $BuildTools 'lib/d8.jar'}
if(!$Aapt2){$Aapt2=Join-Path $BuildTools 'aapt2.exe'}
foreach($f in $PlatformJar,$D8Jar,$Aapt2,"$BuildTools/zipalign.exe","$BuildTools/lib/apksigner.jar","$Jdk/bin/javac.exe"){if(!(Test-Path -LiteralPath $f)){throw "缺少本地构建工具：$f"}}
$build=Join-Path $root 'build';$out=Join-Path $root $(if($Release){'output/release'}else{'output'});New-Item -Type Directory -Force $build,$out|Out-Null
# Isolated staging also prevents stale classes from entering a later build.
$stage=Join-Path $build ([guid]::NewGuid().ToString('N'));New-Item -Type Directory -Force "$stage/gen","$stage/classes","$stage/dex"|Out-Null
$main=Join-Path $root 'app/src/main';$java="$Jdk/bin/java.exe"
Run $Aapt2 @('compile','--dir',"$main/res",'-o',"$stage/res.zip")
$media=& "$PSScriptRoot/media3-deps.ps1" -Cache "$build/media3-artifacts" -Stage "$stage/media3" -Aapt2 $Aapt2
$overlays=@();foreach($res in $media.Resources+@("$stage/res.zip")){$overlays+=@('-R',$res)}
Run $Aapt2 (@('link','-o',"$stage/base.apk",'-I',$PlatformJar,'--manifest',"$main/AndroidManifest.xml",'--java',"$stage/gen",'--auto-add-overlay','--extra-packages',($media.Packages -join ':'))+$overlays)
$src=@(Get-ChildItem "$main/java","$stage/gen" -Recurse -Filter '*.java'|ForEach-Object FullName)
Run "$Jdk/bin/javac.exe" (@('-J-Duser.language=en','-encoding','UTF-8','--release','8','-Xlint:-options','-classpath',((@($PlatformJar)+$media.Jars)-join ';'),'-d',"$stage/classes")+$src)
Run "$Jdk/bin/jar.exe" @('cf',"$stage/classes.jar",'-C',"$stage/classes",'.')
Run $java (@('-cp',$D8Jar,'com.android.tools.r8.D8','--min-api','29','--lib',$PlatformJar,'--output',"$stage/dex","$stage/classes.jar")+$media.Jars)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::Open("$stage/base.apk",[IO.Compression.ZipArchiveMode]::Update)
try {
  foreach($dex in (Get-ChildItem -LiteralPath "$stage/dex" -Filter 'classes*.dex' -File)){
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$dex.FullName,$dex.Name)|Out-Null
  }
  # aapt2 on some Windows installations emits backslashes in asset entry names.
  # Normalize explicitly so Android's AssetManager finds nested Spider files.
  $assets=(Resolve-Path "$main/assets").Path
  foreach($file in Get-ChildItem -LiteralPath $assets -Recurse -File){
    $name='assets/'+$file.FullName.Substring($assets.Length+1).Replace('\','/')
    if($name -ne 'assets/catalog-access.sha256'){[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$file.FullName,$name)|Out-Null}
  }
}finally{$zip.Dispose()}
Run "$BuildTools/zipalign.exe" @('-f','4',"$stage/base.apk","$stage/aligned.apk")
$keyDir=Join-Path $env:USERPROFILE '.android';New-Item -Type Directory -Force $keyDir|Out-Null
$key=Join-Path $keyDir 'living-room-cinema-mobile-debug.p12';$alias='localdebug';$pass='pass:android'
if($Release){
  $key=$env:MOBILE_RELEASE_KEYSTORE;$alias='mobile-release';$pass='env:MOBILE_RELEASE_PASSWORD'
  if(!$key -or !(Test-Path -LiteralPath $key -PathType Leaf) -or !$env:MOBILE_RELEASE_PASSWORD){throw '发布构建需要设置 MOBILE_RELEASE_KEYSTORE 与 MOBILE_RELEASE_PASSWORD'}
}else{
  if(!(Test-Path -LiteralPath $key)){Run "$Jdk/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storetype','PKCS12','-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Living Room Cinema Mobile Local Debug')}
}
Run $java @('-jar',"$BuildTools/lib/apksigner.jar",'sign','--ks',$key,'--ks-pass',$pass,'--ks-key-alias',$alias,'--v1-signing-enabled','true','--v2-signing-enabled','true','--out',"$stage/verified.apk","$stage/aligned.apk")
Run $java @('-jar',"$BuildTools/lib/apksigner.jar",'verify','--verbose','--min-sdk-version','29',"$stage/verified.apk")
$apk=Join-Path $out 'LivingRoomCinema-Mobile.apk';Copy-Item -LiteralPath "$stage/verified.apk" -Destination $apk -Force;Get-Item $apk|Select-Object FullName,Length
