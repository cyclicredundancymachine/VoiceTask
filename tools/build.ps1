param([string[]]$Tasks=@('assembleDebug','testDebugUnitTest','lintDebug','assembleDebugAndroidTest'),[switch]$Offline)
$ErrorActionPreference='Stop'
$taskRoot=Split-Path -Parent $PSScriptRoot
$localConfig=Join-Path $taskRoot '.tooling/toolchain.json'
$config=if(Test-Path -LiteralPath $localConfig){Get-Content -LiteralPath $localConfig -Raw | ConvertFrom-Json}else{$null}
$names=@('JAVA_HOME','ANDROID_HOME','ANDROID_SDK_ROOT','GRADLE_USER_HOME','ANDROID_USER_HOME','ANDROID_PREFS_ROOT','JAVA_TOOL_OPTIONS','TEMP','TMP')
$previous=@{}
foreach($name in $names){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try {
 if(-not $env:JAVA_HOME -and $config){$env:JAVA_HOME=$config.javaHome}
 if(-not $env:ANDROID_HOME -and $config){$env:ANDROID_HOME=$config.sdkRoot}
 if(-not $env:JAVA_HOME -or -not $env:ANDROID_HOME){throw 'Set JAVA_HOME and ANDROID_HOME to JDK 17/21 and Android SDK 36.'}
 $env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
 if(-not $env:GRADLE_USER_HOME -and $config.gradleCache){$env:GRADLE_USER_HOME=$config.gradleCache}
 $env:ANDROID_USER_HOME=Join-Path $taskRoot '.tooling/android-user-home'
 $env:ANDROID_PREFS_ROOT=$null
 $env:TEMP=Join-Path $taskRoot '.tooling/temp';$env:TMP=$env:TEMP
 $taskJavaHome=Join-Path $taskRoot '.tooling/java-user-home'
 foreach($directory in @($env:ANDROID_USER_HOME,$env:TEMP,$taskJavaHome)){New-Item -ItemType Directory -Force -Path $directory | Out-Null}
 $env:JAVA_TOOL_OPTIONS='-Duser.home="'+$taskJavaHome+'" -Djava.io.tmpdir="'+$env:TEMP+'"'
 $arguments=@('--no-daemon','--console=plain','-p',$taskRoot)+$Tasks
 if($Offline){$arguments+='--offline'}
 & (Join-Path $taskRoot 'gradlew.bat') @arguments
 $result=$LASTEXITCODE
} finally {foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}}
exit $result
