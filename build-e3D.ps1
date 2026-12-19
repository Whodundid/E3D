[CmdletBinding()]
param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if ($JdkHome) { $env:JAVA_HOME = $JdkHome }
    if (-not $env:JAVA_HOME) {
        $compiler = Get-Command javac -ErrorAction SilentlyContinue
        if ($compiler) { $env:JAVA_HOME = Split-Path (Split-Path $compiler.Source -Parent) -Parent }
        else {
            $eclipseRoot = Join-Path $env:USERPROFILE 'eclipse'
            if (Test-Path -LiteralPath $eclipseRoot) {
                foreach ($ini in (Get-ChildItem -LiteralPath $eclipseRoot -Recurse -Filter eclipse.ini -ErrorAction SilentlyContinue)) {
                    $lines = Get-Content -LiteralPath $ini.FullName
                    for ($i = 0; $i -lt $lines.Count - 1; $i++) {
                        if ($lines[$i].Trim() -eq '-vm') {
                            $vm = $lines[$i + 1].Trim()
                            if (Test-Path -LiteralPath $vm -PathType Leaf) { $vm = Split-Path $vm -Parent }
                            if (Test-Path -LiteralPath (Join-Path $vm 'javac.exe')) { $env:JAVA_HOME = Split-Path $vm -Parent; break }
                        }
                    }
                    if ($env:JAVA_HOME) { break }
                }
            }
        }
    }
    if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) {
        throw 'JDK 17+ required. Set JAVA_HOME or use -JdkHome C:\path\to\jdk.'
    }
    $javac = Join-Path $env:JAVA_HOME 'bin/javac.exe'
    $java = Join-Path $env:JAVA_HOME 'bin/java.exe'
    $jar = Join-Path $env:JAVA_HOME 'bin/jar.exe'
    $build = Join-Path $PSScriptRoot '.e3D-build'
    $libraryClasses = Join-Path $build 'e3D-classes'
    $libraryJar = Join-Path $build 'e3D.jar'
    $libraryList = Join-Path $build 'e3D-sources.txt'
    New-Item -ItemType Directory -Force -Path $libraryClasses | Out-Null
    # remove obsolete bytecode when a source file moves or changes its package
    Get-ChildItem -LiteralPath $libraryClasses -Recurse -File -Filter '*.class' | Remove-Item
    $utf8 = [Text.UTF8Encoding]::new($false)
    $librarySources = @(Get-ChildItem -LiteralPath 'src/main/java/e3D' -Recurse -Filter '*.java' | ForEach-Object { '"' + $_.FullName.Replace('\','/') + '"' })
    [IO.File]::WriteAllLines($libraryList,$librarySources,$utf8)
    & $javac --release 17 -encoding UTF-8 -classpath $libraryClasses -d $libraryClasses "@$libraryList"
    if ($LASTEXITCODE -ne 0) { throw 'Renderer compilation failed.' }
    & $jar --create --file $libraryJar -C $libraryClasses e3D
    if ($LASTEXITCODE -ne 0) { throw 'Renderer packaging failed.' }
    Write-Host "Built $libraryJar"
    $testClasses = Join-Path $build 'test-classes'
    New-Item -ItemType Directory -Force -Path $testClasses | Out-Null
    & $javac --release 17 -encoding UTF-8 -classpath $libraryJar -d $testClasses 'src/test/java/e3D/SceneTest.java' 'src/test/java/e3D/ScenePanelTest.java' 'src/test/java/e3D/RaycastTest.java' 'src/test/java/e3D/RasterThreadTest.java'
    if ($LASTEXITCODE -ne 0) { throw 'Scene test compilation failed.' }
    & $java '-Djava.awt.headless=true' -classpath "$libraryJar;$testClasses" e3D.SceneTest (Join-Path $build 'cubes.png')
    if ($LASTEXITCODE -ne 0) { throw 'Scene test failed.' }
    & $java '-Djava.awt.headless=true' -classpath "$libraryJar;$testClasses" e3D.ScenePanelTest
    if ($LASTEXITCODE -ne 0) { throw 'Swing scene panel test failed.' }
    & $java '-Djava.awt.headless=true' -classpath "$libraryJar;$testClasses" e3D.RaycastTest
    if ($LASTEXITCODE -ne 0) { throw 'Raycast test failed.' }
    & $java '-Djava.awt.headless=true' -classpath "$libraryJar;$testClasses" e3D.RasterThreadTest --tiles $testClasses
    if ($LASTEXITCODE -ne 0) { throw 'Parallel rasterization test failed.' }
} finally {
    Pop-Location
}
