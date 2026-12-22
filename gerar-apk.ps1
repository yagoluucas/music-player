# Atualize versionCode e versionName em app/build.gradle.kts antes de cada nova entrega.
# A chave privada permanece em .android, fora do projeto e do processo do Gradle.
param([switch]$Publicar)
$ErrorActionPreference = 'Stop'
$keyDir = Join-Path $env:USERPROFILE '.android/muusica'
$key = Join-Path $keyDir 'muusica.p12'
$passwordFile = Join-Path $keyDir 'senha.dpapi'
$fingerprint = '7EC2F0F47B837E085D6D778FFBB1E754AAA23E654EB5C18677A372AF1D600931'
if (!(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $passwordFile)) {
    throw 'Chave do Muusica ausente. Restaure a chave original para permitir atualizacoes.'
}

$previousJava = $env:JAVA_HOME
Push-Location $PSScriptRoot
try {
    $studioJava = Join-Path $env:ProgramFiles 'Android/Android Studio/jbr'
    if (Test-Path -LiteralPath $studioJava) { $env:JAVA_HOME = $studioJava }
    $java = Join-Path $env:JAVA_HOME 'bin/java.exe'
    $sdk = $env:ANDROID_HOME
    if (!$sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    $tools = Join-Path $sdk 'build-tools/35.0.0'
    $signer = Join-Path $tools 'lib/apksigner.jar'
    $package = 'br.com.yagoluucas.muusica'

    & .\gradlew.bat --console=plain :app:assembleRelease :app:testReleaseUnitTest
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar ou testar o app.' }

    $release = 'app/build/outputs/apk/release'
    $metadata = Get-Content -Raw -LiteralPath "$release/output-metadata.json" | ConvertFrom-Json
    if ($metadata.applicationId -ne $package -or $metadata.variantName -ne 'release') {
        throw 'Identificador ou tipo de build inesperado.'
    }
    $variant = $metadata.elements[0]
    $unsigned = Join-Path $release $variant.outputFile
    $signed = 'app/build/muusica-signed.apk'
    $secret = Get-Content -Raw -LiteralPath $passwordFile | ConvertTo-SecureString
    try {
        $env:MUUSICA_KEYSTORE_PASSWORD = [System.Net.NetworkCredential]::new('', $secret).Password
        & $java -jar $signer sign --ks $key --ks-key-alias muusica --ks-type PKCS12 `
            --ks-pass env:MUUSICA_KEYSTORE_PASSWORD --key-pass env:MUUSICA_KEYSTORE_PASSWORD `
            --v4-signing-enabled false --out $signed $unsigned
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao assinar o APK.' }
    } finally {
        $env:MUUSICA_KEYSTORE_PASSWORD = $null
        $secret.Dispose()
    }

    $report = & $java -jar $signer verify --verbose --print-certs $signed
    if ($LASTEXITCODE -ne 0 -or !($report -match "certificate SHA-256 digest: $fingerprint$")) {
        throw 'Assinatura invalida ou certificado diferente do original.'
    }
    $manifest = & "$tools/aapt2.exe" dump badging $signed
    if ($LASTEXITCODE -ne 0 -or ($manifest -match 'application-debuggable') -or
        !($manifest -like "package: name='$package' versionCode='$($variant.versionCode)'*")) {
        throw 'Manifesto inesperado no APK assinado.'
    }
    & "$tools/zipalign.exe" -c 4 $signed
    if ($LASTEXITCODE -ne 0) { throw 'O arquivo nao esta alinhado.' }

    # Confira tambem as permissoes trazidas por dependencias no APK final.
    $restricted = 'READ_MEDIA_AUDIO|MANAGE_EXTERNAL_STORAGE|REQUEST_INSTALL_PACKAGES|SYSTEM_ALERT_WINDOW|BIND_ACCESSIBILITY_SERVICE|QUERY_ALL_PACKAGES'
    if ($manifest -match "android\.permission\.($restricted)'") {
        throw 'Permissao inesperada no APK. Revise o manifesto antes de distribuir.'
    }

    New-Item -ItemType Directory -Force -Path 'dist' | Out-Null
    $output = "dist/Muusica-$($variant.versionName).apk"
    Copy-Item -LiteralPath $signed -Destination $output
    Get-FileHash -LiteralPath $output -Algorithm SHA256 | Format-List
    if ($Publicar) {
        $commit = git rev-parse HEAD
        if ($LASTEXITCODE -ne 0 -or !$commit) { throw 'Commit indisponivel.' }
        $changes = git status --porcelain --untracked-files=normal
        if ($LASTEXITCODE -ne 0 -or $changes) { throw 'Confira as alteracoes locais antes de publicar.' }
        $tag = "v$($variant.versionName)"
        & gh release create $tag $output --repo yagoluucas/music-player --target $commit --latest `
            --title "Muusica $($variant.versionName)" --generate-notes
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao publicar a release no GitHub.' }
        return
    }
    Write-Host "GitHub Releases - tag v$($variant.versionName) - anexe $output"
    Write-Host 'https://github.com/yagoluucas/music-player/releases/new'
} finally {
    $env:JAVA_HOME = $previousJava
    Pop-Location
}
