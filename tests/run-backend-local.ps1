param([switch]$RunTests)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
$env:CI = 'true'
$env:NO_UPDATE_NOTIFIER = '1'
$env:XDG_CONFIG_HOME = Join-Path $PWD '.cache\firebase-cli-backend'
$env:FIREBASE_TOKEN = $null
$env:GOOGLE_APPLICATION_CREDENTIALS = $null
$env:FIREBASE_CONFIG = $null
if (-not (Get-Command java.exe -ErrorAction SilentlyContinue)) {
    $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
}

$firebase = '.\node_modules\.bin\firebase.cmd'
$options = @('--project', 'demo-dialink', '--only', 'auth,firestore,functions', '--non-interactive')
if ($RunTests) {
    & $firebase emulators:exec @options 'node --test --test-reporter=spec tests/backend.test.mjs'
} else {
    & $firebase emulators:start @options
}
exit $LASTEXITCODE
