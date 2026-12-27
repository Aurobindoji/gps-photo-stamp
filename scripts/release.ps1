<#
    Makes a release on the PC that has the signing keys. In the project folder run

        release.bat            newest main, tests, build, signature, checks; the files go to the draft on GitHub
        release.bat publish    makes that draft public, once the APK has been tried on a phone

    Needs git, a JDK (17 to 24), the Android SDK and signing\keystore.properties (see gradle\signing.gradle.kts).
    With GitHub CLI signed in ("gh auth login") the files are uploaded; otherwise the right page and folder open.
    The messages are Hindi in Latin letters, because older Windows consoles cannot show Devanagari.
#>
param([ValidateSet('', 'publish')][string]$Action = '')

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'             # its display makes downloads slow
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$repo = 'Aurobindoji/gps-photo-stamp'
$page = "https://github.com/$repo/releases"
Set-Location (Split-Path $PSScriptRoot)

function Step([string]$text) { Write-Host "`n== $text" -ForegroundColor Cyan }
function Good([string]$text) { Write-Host "   $text" -ForegroundColor Green }
function Stop-Here([string]$text) {
    Write-Host "`nRUK GAYA: $text" -ForegroundColor Yellow
    exit 1
}

function Read-Version {
    $text = Get-Content 'app\build.gradle.kts' -Raw
    if ($text -match 'versionCode\s*=\s*(\d+)') { $script:code = [int]$Matches[1] }
    if ($text -match 'versionName\s*=\s*"([^"]+)"') { $script:version = $Matches[1] }
    if (-not $code -or -not $version) { Stop-Here 'app\build.gradle.kts me version nahi mila.' }
    $script:tag = "v$version"
    $script:apk = "build\release\GPSPhotoStamp-$tag.apk"
    $script:mapping = "build\release\GPSPhotoStamp-$tag-mapping.txt"
}

# The first JDK that Gradle can run on. Its file "release" says which version it is.
function Find-Jdk {
    $places = @($env:JAVA_HOME)
    $java = Get-Command java -ErrorAction SilentlyContinue
    if ($java) { $places += Split-Path (Split-Path $java.Source) }
    $places += "$env:ProgramFiles\Android\Android Studio\jbr"
    foreach ($folder in "$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft", "$env:USERPROFILE\.jdks", "$env:USERPROFILE\Android") {
        $places += Get-ChildItem $folder -Directory -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName }
    }
    foreach ($place in $places) {
        if (-not $place -or -not (Test-Path "$place\bin\javac.exe") -or -not (Test-Path "$place\release")) { continue }
        if ((Get-Content "$place\release" -Raw) -match 'JAVA_VERSION="(\d+)' -and [int]$Matches[1] -in 17..24) { return $place }
    }
}

function Find-Sdk {
    $places = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)
    if ((Test-Path 'local.properties') -and (Get-Content 'local.properties' -Raw) -match '(?m)^\s*sdk\.dir\s*=\s*(.+?)\s*$') {
        $places += $Matches[1].Replace('\\', '\').Replace('\:', ':')
    }
    $places += "$env:LOCALAPPDATA\Android\Sdk"
    $places | Where-Object { $_ -and (Test-Path "$_\build-tools") } | Select-Object -First 1
}

# GitHub CLI, if it is there and signed in
function Find-Gh {
    $ErrorActionPreference = 'Continue'              # here in this function only: gh reports on stderr
    $found = Get-Command gh -ErrorAction SilentlyContinue
    $path = if ($found) { $found.Source } else { "$env:ProgramFiles\GitHub CLI\gh.exe" }
    if (-not (Test-Path $path)) { return }
    & $path auth status 2>&1 | Out-Null
    if ($LASTEXITCODE -eq 0) { $path }
}

# The release on GitHub, also when it is only a draft; nothing when there is none
function Get-Release([string]$gh) {
    $ErrorActionPreference = 'Continue'
    $answer = & $gh release view $tag --repo $repo --json 'isDraft,assets' 2>$null
    if ($LASTEXITCODE -eq 0) { "$answer" | ConvertFrom-Json }
}

if ($Action -eq 'publish') {
    Read-Version
    if (-not (Test-Path $apk)) { Stop-Here "$apk nahi mili. Pehle release.bat chalayein." }
    $gh = Find-Gh
    if (-not $gh) {
        Start-Process $page
        Stop-Here "GitHub CLI me login nahi hai. Khule page par draft '$tag' ke aage pencil dabayein, phir 'Publish release'."
    }
    $release = Get-Release $gh
    if (-not $release) { Stop-Here "GitHub par $tag ka draft nahi mila. Pehle release.bat chalayein." }
    if (-not $release.isDraft) { Stop-Here "$tag pehle hi jaari ho chuki hai." }
    $there = $release.assets | Where-Object { $_.name -eq (Split-Path $apk -Leaf) }
    if (-not $there -or $there.size -ne (Get-Item $apk).Length) { Stop-Here 'Draft me ye APK nahi hai. release.bat dobara chalayein.' }
    $answer = Read-Host "`nKya ye APK pichhle version wale phone par lagakar dekh li hai? Jaari karne ke liye haan likhein"
    if ($answer -notmatch '^\s*(haan|han|ha|yes|y)\s*$') { Stop-Here 'Kuchh jaari nahi kiya gaya.' }
    & $gh release edit $tag --repo $repo --draft=false --latest
    if ($LASTEXITCODE) { Stop-Here 'GitHub ne mana kar diya, upar ka sandesh dekhein.' }
    Good "$tag jaari ho gayi: $page/latest"
    exit 0
}

Step '1/6 Zaroori cheezein'
if (-not (Test-Path 'signing\keystore.properties')) {
    Stop-Here 'signing\keystore.properties nahi mili. Release sirf us PC par ban sakti hai jis par signing ki chabiyan hain.'
}
$jdk = Find-Jdk
if (-not $jdk) { Stop-Here 'JDK 17 nahi mila. Use https://adoptium.net se lagayein.' }
$sdk = Find-Sdk
if (-not $sdk) { Stop-Here 'Android SDK nahi mila. ANDROID_HOME set karein, ya local.properties me sdk.dir likhein.' }
$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
Good "JDK: $jdk"
Good "Android SDK: $sdk"

Step '2/6 GitHub se taaza main'
# Other files may lie around, but nothing may get into the APK that is not on GitHub
$changed = @(git status --porcelain --untracked-files=no) + @(git status --porcelain -- app gradle)
if ($changed) { Stop-Here 'Is folder me aise badlav hain jo commit nahi hue. "git status" se dekhein, phir commit karein ya hatayein.' }
git checkout -q main
if ($LASTEXITCODE) { Stop-Here 'main branch nahi khuli, upar ka sandesh dekhein.' }
git pull -q --ff-only origin main
if ($LASTEXITCODE) { Stop-Here 'main taaza nahi hua, upar ka sandesh dekhein.' }
$commit = git rev-parse HEAD
if ($commit -ne (git rev-parse origin/main)) { Stop-Here 'Yahan ke main me aise commit hain jo GitHub par nahi hain. Pehle unhe push karein.' }
Read-Version
Good "$tag (versionCode $code), commit $($commit.Substring(0, 7))"

# What people have now. The new APK must replace exactly this one on their phones.
$published = Invoke-RestMethod "https://api.github.com/repos/$repo/releases/latest" -Headers @{ 'User-Agent' = 'release-script' }
if ($published.tag_name -eq $tag) {
    Stop-Here "$tag pehle hi jaari ho chuki hai. Nayi release ke liye app\build.gradle.kts me versionCode aur versionName badhayein."
}

Step '3/6 Test, build aur signature (pehli baar kuchh minute lagenge)'
.\gradlew.bat testDebugUnitTest signRelease
if ($LASTEXITCODE) { Stop-Here 'Test ya build me galti aayi, upar ka sandesh dekhein.' }
New-Item -ItemType Directory -Force 'build\release' | Out-Null
Copy-Item 'app\build\outputs\GPSPhotoStamp.apk' $apk -Force
Copy-Item 'app\build\outputs\GPSPhotoStamp-mapping.txt' $mapping -Force
Good ("{0}, {1:N2} MB" -f $apk, ((Get-Item $apk).Length / 1MB))

Step "4/6 Kya ye $($published.tag_name) ke upar update ki tarah lagegi?"
$old = "build\release\published-$($published.tag_name).apk"
if (-not (Test-Path $old)) {
    $asset = $published.assets | Where-Object { $_.name -like '*.apk' } | Select-Object -First 1
    Invoke-WebRequest $asset.browser_download_url -OutFile "$old.part" -UseBasicParsing
    if ((Get-Item "$old.part").Length -ne $asset.size) { Stop-Here "$($asset.name) poori download nahi hui. Dobara chalayein." }
    Move-Item "$old.part" $old
}
$tools = "$sdk\build-tools\36.0.0"
# Since the change of keys an APK carries two signatures: Android 9 and later look at the new one, older phones at the old one
function Get-Signers([string]$file) {
    $found = foreach ($phones in @('--min-sdk-version', '28'), @('--max-sdk-version', '27')) {
        $lines = & "$jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" verify --print-certs $phones $file
        if ($LASTEXITCODE) { Stop-Here "$file ka signature sahi nahi hai." }
        $lines | ForEach-Object { if ($_ -match 'certificate SHA-256 digest: (\w+)') { $Matches[1] } }
    }
    $found -join ' '
}
function Get-App([string]$file) {
    $first = & "$tools\aapt2.exe" dump badging $file | Select-Object -First 1
    if ($first -notmatch "package: name='([^']+)' versionCode='(\d+)'") { Stop-Here "$file padhi nahi ja saki." }
    @{ Name = $Matches[1]; Code = [int]$Matches[2] }
}
$new = Get-App $apk
$now = Get-App $old
if ($new.Name -ne $now.Name) { Stop-Here "Ye doosra app hai: $($new.Name) ki jagah $($now.Name) chahiye." }
if ($new.Code -le $now.Code) { Stop-Here "versionCode $($new.Code) naya nahi hai, logon ke paas $($now.Code) hai." }
if ((Get-Signers $apk) -ne (Get-Signers $old)) {
    Stop-Here "Signing ki chabiyan $($published.tag_name) wali nahi hain. Aisi APK kisi ke phone par update nahi hogi, ise jaari na karein."
}
Good "Haan: wahi app, wahi chabiyan, naya versionCode ($($now.Code) se $($new.Code))"

Step '5/6 GitHub ka draft'
$files = @($apk, $mapping)
$gh = Find-Gh
if ($gh) {
    $release = Get-Release $gh
    if (-not $release) {
        # The notes are this version's part of the changelog
        $notes = if ((Get-Content 'CHANGELOG.md' -Raw -Encoding UTF8) -match "(?s)## $([regex]::Escape($version))\s+(.*?)(?=\n## |\z)") { $Matches[1] } else { $tag }
        [IO.File]::WriteAllText("$PWD\build\release\notes.md", $notes)
        & $gh release create $tag --repo $repo --draft --target $commit --title "GPS Photo Stamp $tag" --notes-file 'build\release\notes.md'
    } else {
        & $gh release edit $tag --repo $repo --target $commit
    }
    if ($LASTEXITCODE) { Stop-Here 'Draft nahi bana, upar ka sandesh dekhein.' }
    & $gh release upload $tag $files --repo $repo --clobber
    if ($LASTEXITCODE) { Stop-Here 'Files upload nahi huin, upar ka sandesh dekhein.' }
    Good 'APK aur mapping file draft me pahunch gayin.'
} else {
    Start-Process $page
    Start-Process explorer.exe "/select,`"$PWD\$apk`""
    Good "GitHub CLI me login nahi hai, isliye page aur folder khol diye hain. Draft '$tag' ke aage pencil dabayein,"
    Good "neeche 'Attach binaries' me ye do files dalein aur 'Save draft' dabayein:"
    $files | ForEach-Object { Good "  $PWD\$_" }
}

Step '6/6 Ab aapki baari'
Write-Host "   1. $apk ko aise phone par lagayein jisme $($published.tag_name) laga ho."
Write-Host '      Wo update ki tarah lagni chahiye, aur purani settings bani rahni chahiye.'
Write-Host '   2. Theek chale to jaari karein:  release.bat publish'
exit 0
