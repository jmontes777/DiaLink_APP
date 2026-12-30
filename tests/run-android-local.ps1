# Windows. Usar solo la instancia temporal creada por esta prueba.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
$env:CI = 'true'
$env:NO_UPDATE_NOTIFIER = '1'
$env:XDG_CONFIG_HOME = Join-Path $PWD '.cache\firebase-cli'
$env:FIREBASE_TOKEN = $null
$env:GOOGLE_APPLICATION_CREDENTIALS = $null
$env:FIREBASE_CONFIG = $null
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$emu = Join-Path $sdk 'emulator\emulator.exe'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$env:DIALINK_ADB = $adb
$serial = 'emulator-5584'
if ((& $adb devices) -match $serial) { throw 'Puerto 5584 ocupado' }
if ((& $emu -list-avds) -notcontains 'Pixel_8') { throw 'Se requiere el AVD Pixel_8' }
& "$PSScriptRoot\build-android-local.ps1"

$proxy = Start-Process -FilePath 'node.exe' -ArgumentList 'tests/local-proxy.mjs' -WindowStyle Hidden -PassThru
$avd = $null
try {
    Start-Sleep -Seconds 2
    if ($proxy.HasExited) { throw 'Proxy local no disponible' }
    # Bloquear TCP desde el arranque. Solo se permite el proxy local en la interfaz virtual de datos.
    $arguments = @(
        '-avd','Pixel_8','-port','5584','-read-only','-no-snapshot','-no-boot-anim',
        '-no-audio','-no-window','-no-metrics','-dns-server','127.0.0.1',
        '-network-user-mode-options','ipv6=off','-wifi-user-mode-options','ipv6=off',
        '-http-proxy','http://127.0.0.1:1'
    )
    $avd = Start-Process -FilePath $emu -ArgumentList $arguments -WindowStyle Hidden -PassThru
    $end = (Get-Date).AddSeconds(300)
    do {
        Start-Sleep -Seconds 3
        if ($avd.HasExited -or (Get-Date) -gt $end) { throw 'No se pudo iniciar el AVD temporal' }
    } until ((& $adb devices) -match "$serial\s+device" -and
             (& $adb -s $serial shell getprop sys.boot_completed) -eq '1')

    # El servicio de telefonía puede tardar después de sys.boot_completed.
    Start-Sleep -Seconds 10
    & $adb -s $serial shell cmd connectivity airplane-mode disable
    & $adb -s $serial shell svc wifi enable
    Start-Sleep -Seconds 15
    $end = (Get-Date).AddSeconds(120)
    do {
        & $adb -s $serial shell svc data enable
        & $adb -s $serial shell svc wifi disable
        Start-Sleep -Seconds 5
        $routes = & $adb -s $serial shell ip route
        if ((Get-Date) -gt $end) { throw 'Falta la interfaz virtual de datos' }
    } until (($routes -match '10\.0\.2\.0/24 dev eth0') -and !($routes -match 'dev wlan0'))
    Write-Output 'Interfaz de datos local preparada'
    $configured = & $adb -s $serial emu proxy set http://127.0.0.1:18585
    if ($proxy.HasExited -or !($configured -match 'OK')) { throw 'Error de aislamiento del AVD' }

    $activation = $env:DIALINK_ACTIVATION_ONLY -eq '1'
    $services = if ($activation -or $env:DIALINK_ADMISSION_ONLY -eq '1') { 'auth,firestore,functions' } else { 'auth,firestore' }
    $cli = @('.\node_modules\firebase-tools\lib\bin\firebase.js')
    if ($activation) { $cli = @('--require', './tests/hide-verification-link.cjs') + $cli }
    & node.exe @cli emulators:exec --project demo-dialink --only $services --non-interactive "node tests/android-persistence.mjs"
    if ($LASTEXITCODE) { throw 'Fallo en la prueba de persistencia' }
} finally {
    if ($avd -and !$avd.HasExited) { & $adb -s $serial emu kill }
    if (!$proxy.HasExited) { Stop-Process -Id $proxy.Id }
}
