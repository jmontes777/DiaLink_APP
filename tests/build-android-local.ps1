# Compilar los mismos fuentes en una carpeta aislada sin copiar google-services.json.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
$dir = Join-Path $PWD ('.cache\integration-' + [guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path "$dir\app\src\debug\res\xml" | Out-Null
Copy-Item -LiteralPath 'gradle' -Destination $dir -Recurse
Copy-Item -LiteralPath 'gradle.properties','settings.gradle.kts','build.gradle.kts','local.properties' -Destination $dir
Copy-Item -LiteralPath 'app\build.gradle.kts' -Destination "$dir\app"
Copy-Item -LiteralPath 'app\src\main' -Destination "$dir\app\src" -Recurse
New-Item -ItemType Directory -Path "$dir\app\src\androidTest\java" | Out-Null
Copy-Item -LiteralPath 'tests\AndroidPersistenceTest.kt' -Destination "$dir\app\src\androidTest\java"
if ($env:DIALINK_PRESCRIPTION_ONLY -eq '1') {
    foreach ($test in 'AppNavigationTest.kt','PatientAccessibilityTest.kt') {
        Copy-Item -LiteralPath "app\src\androidTest\java\com\example\dialinkapp\$test" -Destination "$dir\app\src\androidTest\java"
    }
}
if ($env:DIALINK_LIQUID_ONLY -eq '1') {
    foreach ($test in 'PatientAccessibilityTest.kt','PatientFormsTest.kt') {
        Copy-Item -LiteralPath "app\src\androidTest\java\com\example\dialinkapp\$test" -Destination "$dir\app\src\androidTest\java"
    }
}
if ($env:DIALINK_DOCTOR_ONLY -eq '1') {
    Copy-Item -LiteralPath 'app\src\androidTest\java\com\example\dialinkapp\DoctorPanelTest.kt' -Destination "$dir\app\src\androidTest\java"
}
@'
{
  "project_info": { "project_id": "demo-dialink", "project_number": "123456789012" },
  "client": [{
    "client_info": {
      "mobilesdk_app_id": "1:123456789012:android:0000000000000000000000",
      "android_client_info": { "package_name": "com.example.dialinkapp" }
    },
    "api_key": [{ "current_key": "demo-dialink-only" }]
  }],
  "configuration_version": "1"
}
'@ | Set-Content "$dir\app\google-services.json" -Encoding ascii
@'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
          xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
    <application android:networkSecurityConfig="@xml/local_only">
        <provider android:name="com.google.firebase.provider.FirebaseInitProvider"
                  tools:node="remove" />
    </application>
</manifest>
'@ | Set-Content "$dir\app\src\debug\AndroidManifest.xml" -Encoding ascii
@'
<network-security-config>
    <base-config cleartextTrafficPermitted="false"><trust-anchors /></base-config>
    <domain-config cleartextTrafficPermitted="true"><domain>10.0.2.2</domain></domain-config>
</network-security-config>
'@ | Set-Content "$dir\app\src\debug\res\xml\local_only.xml" -Encoding ascii

.\gradlew.bat --offline --console=plain -p $dir :app:assembleDebug :app:assembleDebugAndroidTest
if ($LASTEXITCODE) { throw 'Error al compilar los APK de integración' }
$env:DIALINK_TEST_APKS = "$dir\app\build\outputs\apk"
Write-Output "APK temporales en $env:DIALINK_TEST_APKS"
