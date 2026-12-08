param([ValidateRange(1024,65535)][int]$Port=8080,[switch]$Stop,[switch]$ResetLogin)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$root=$PSScriptRoot
$runtime=Join-Path $root '.qor-runtime'
New-Item -ItemType Directory -Path $runtime -Force | Out-Null
$settings=Import-PowerShellDataFile (Join-Path $root 'local-settings.psd1')
$dbPort=[int]$settings.DbPort
$dbName=[string]$settings.DbName
$dbAdmin=[string]$settings.DbAdmin
if ($dbName -notmatch '^[a-z][a-z0-9_]{0,40}$' -or $dbAdmin -notmatch '^[a-zA-Z0-9_]+$' -or $dbPort -lt 1 -or $dbPort -gt 65535) { throw 'Invalid local-settings.psd1' }
$jar=Join-Path $root 'target\qor-mobile-1.0.0.jar'
$pidFile=Join-Path $runtime "server-$Port.pid"
$url="http://localhost:$Port"
function Own-Process {
    if (!(Test-Path -LiteralPath $pidFile)) { return $null }
    $number=0
    if (![int]::TryParse((Get-Content -LiteralPath $pidFile -Raw).Trim(),[ref]$number)) { return $null }
    $p=Get-CimInstance Win32_Process -Filter "ProcessId = $number" -ErrorAction SilentlyContinue
    if ($p -and $p.Name -ieq 'java.exe' -and $p.CommandLine -and $p.CommandLine.IndexOf($jar,[StringComparison]::OrdinalIgnoreCase) -ge 0) { return Get-Process -Id $number -ErrorAction SilentlyContinue }
    return $null
}
function Test-Port([int]$n) {
    $client=New-Object System.Net.Sockets.TcpClient
    try { $task=$client.ConnectAsync('127.0.0.1',$n); return ($task.Wait(500) -and $client.Connected) } catch { return $false } finally { $client.Dispose() }
}
function Test-Ready {
    try { $r=Invoke-RestMethod -Uri "${url}/api/ready" -TimeoutSec 3; return ($r.ready -eq $true -and $r.app -eq 'QOR Mobile') } catch { return $false }
}
function Find-Jdk {
    $paths=@($env:JAVA_HOME)
    $c=Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($c) { $paths+=Split-Path (Split-Path $c.Source) }
    $bases=@("$env:ProgramFiles\Java","$env:ProgramFiles\Eclipse Adoptium","$env:ProgramFiles\Microsoft","$env:ProgramFiles\Amazon Corretto","$env:ProgramFiles\BellSoft","$env:ProgramFiles\Zulu","$env:USERPROFILE\.jdks","$env:LOCALAPPDATA\Programs\Eclipse Adoptium")
    foreach ($base in $bases) { if (Test-Path -LiteralPath $base) { $paths+=@(Get-ChildItem -LiteralPath $base -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object FullName) } }
    foreach ($p in $paths) {
        if ($p -and (Test-Path -LiteralPath (Join-Path $p 'bin\javac.exe')) -and (Test-Path -LiteralPath (Join-Path $p 'release'))) {
            if ((Get-Content -LiteralPath (Join-Path $p 'release') -Raw) -match '(?m)^JAVA_VERSION="21(?:[.\-+]|\")') { return $p }
        }
    }
    throw 'JDK 21 not found. Install JDK 21 or set JAVA_HOME to your JDK 21 folder. See README.md.'
}
function Find-PgBin {
    if ($settings.PgBin -and (Test-Path -LiteralPath (Join-Path $settings.PgBin 'psql.exe'))) { return $settings.PgBin }
    $c=Get-Command psql.exe -ErrorAction SilentlyContinue
    if ($c) { return Split-Path $c.Source }
    $base=Join-Path $env:ProgramFiles 'PostgreSQL'
    if (Test-Path -LiteralPath $base) {
        foreach ($d in (Get-ChildItem -LiteralPath $base -Directory | Sort-Object @{Expression={if ($_.Name -match '^\d+$') {[int]$_.Name} else {0}}} -Descending)) {
            $p=Join-Path $d.FullName 'bin'; if (Test-Path -LiteralPath (Join-Path $p 'psql.exe')) { return $p }
        }
    }
    throw 'PostgreSQL command-line tools not found. Install PostgreSQL or set PgBin in local-settings.psd1.'
}
function Find-Maven {
    $c=Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if ($c) { return $c.Source }
    foreach ($h in @($env:MAVEN_HOME,$env:M2_HOME)) { if ($h) { $p=Join-Path $h 'bin\mvn.cmd'; if (Test-Path -LiteralPath $p) { return $p } } }
    foreach ($base in @("$env:ProgramFiles\JetBrains","$env:LOCALAPPDATA\Programs","$env:LOCALAPPDATA\JetBrains\Toolbox\apps")) {
        if (Test-Path -LiteralPath $base) {
            $found=Get-ChildItem -LiteralPath $base -Directory -ErrorAction SilentlyContinue | Where-Object Name -Match 'IntelliJ|IDEA'
            foreach ($d in $found) {
                $p=Join-Path $d.FullName 'plugins\maven\lib\maven3\bin\mvn.cmd'; if (Test-Path -LiteralPath $p) { return $p }
                $nested=Get-ChildItem -LiteralPath $d.FullName -Filter mvn.cmd -File -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
                if ($nested) { return $nested.FullName }
            }
        }
    }
    $version='3.9.11'
    $maven=Join-Path $runtime "apache-maven-$version\bin\mvn.cmd"
    if (Test-Path -LiteralPath $maven) { return $maven }
    Write-Host 'Maven not found. Downloading official Apache Maven (first run only)...'
    [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
    $download="https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.zip"
    $zip=Join-Path $runtime 'maven.zip'; $checksum="$zip.sha512"
    Invoke-WebRequest -UseBasicParsing -Uri $download -OutFile $zip
    Invoke-WebRequest -UseBasicParsing -Uri "$download.sha512" -OutFile $checksum
    $expected=((Get-Content -LiteralPath $checksum -Raw).Trim() -split '\s+')[0]
    if ($expected -notmatch '^[a-fA-F0-9]{128}$' -or (Get-FileHash -LiteralPath $zip -Algorithm SHA512).Hash -ine $expected) { throw 'Maven download checksum mismatch.' }
    Expand-Archive -LiteralPath $zip -DestinationPath $runtime -Force
    Remove-Item -LiteralPath $zip,$checksum -Force
    if (!(Test-Path -LiteralPath $maven)) { throw 'Maven extraction failed.' }; return $maven
}
function Sql([string]$user,[string]$password,[string]$database,[string[]]$arguments,[switch]$Quiet) {
    $saved=$env:PGPASSWORD; $old=$ErrorActionPreference
    try {
        $env:PGPASSWORD=$password; $env:PGCONNECT_TIMEOUT='5'; $env:PGCLIENTENCODING='UTF8'; $ErrorActionPreference='Continue'
        $output=& $script:psql -X -w -h 127.0.0.1 -p $dbPort -U $user -d $database -v ON_ERROR_STOP=1 @arguments 2>&1
        $code=$LASTEXITCODE
        if (!$Quiet -and $code -ne 0) { $output | ForEach-Object { Write-Host $_ -ForegroundColor Red } }
        return @{Ok=($code -eq 0);Text=(($output | ForEach-Object ToString) -join "`n").Trim()}
    } finally { $ErrorActionPreference=$old; $env:PGPASSWORD=$saved }
}
function Read-DbAdminPassword {
    Write-Host "Enter the password you chose when installing PostgreSQL (user: $dbAdmin)."
    Write-Host 'This is NOT the website manager password. Input is hidden.'
    $secret=Read-Host 'PostgreSQL password' -AsSecureString
    $ptr=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr); $secret.Dispose() }
}
function Start-PgIfNeeded {
    if (Test-Port $dbPort) { return }
    $services=@(Get-Service -Name 'postgresql*' -ErrorAction SilentlyContinue)
    foreach ($s in $services) { if ($s.Status -eq 'Stopped') { try { Start-Service -Name $s.Name -ErrorAction Stop } catch { Write-Host "Could not start $($s.Name). Start it in Windows Services as administrator." -ForegroundColor Yellow } } }
    for ($i=0;$i -lt 10;$i++) { if (Test-Port $dbPort) { return }; Start-Sleep -Seconds 1 }
    throw "PostgreSQL is not listening on port $dbPort. Start your PostgreSQL service or correct DbPort in local-settings.psd1."
}
function Prepare-Db {
    $probe=Sql 'qor_app' 'qor_app_demo' $dbName @('-Atqc',"SELECT count(*) FROM public.products") -Quiet
    if (!$probe.Ok) {
        $adminPassword=Read-DbAdminPassword
        try {
            $check=Sql $dbAdmin $adminPassword 'postgres' @('-Atqc',"SELECT count(*) FROM pg_database WHERE datname='$dbName'")
            if (!$check.Ok) { throw 'PostgreSQL login failed. Check its administrator password and port.' }
            if ($check.Text -eq '0') { $created=Sql $dbAdmin $adminPassword 'postgres' @('-c',"CREATE DATABASE $dbName"); if (!$created.Ok) { throw 'Could not create QOR database.' } }
            $existing=Sql $dbAdmin $adminPassword $dbName @('-Atqc',"SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname NOT IN ('pg_catalog','information_schema') AND n.nspname NOT LIKE 'pg_%' AND c.relkind IN ('r','p','v','m','f','S')")
            if (!$existing.Ok) { throw 'Could not inspect QOR database.' }
            if ($existing.Text -ne '0') { throw "Database $dbName already contains objects but QOR login failed. Nothing was overwritten. Check its roles/passwords or choose a new empty database name in local-settings.psd1." }
            Write-Host 'Creating QOR tables, role permissions, audit triggers and 20 demo phones...'
            $init=Sql $dbAdmin $adminPassword $dbName @('--single-transaction','-f',(Join-Path $root 'db\01_schema.sql'),'-f',(Join-Path $root 'db\02_seed.sql'))
            if (!$init.Ok) { throw 'Database initialization failed. The transaction was rolled back.' }
        } finally { $adminPassword=$null }
    }
    foreach ($role in @('app','manager','warehouse','backup')) {
        $r=Sql "qor_$role" "qor_${role}_demo" $dbName @('-Atqc','SELECT count(*) FROM public.products')
        if (!$r.Ok) { throw "Database role qor_$role cannot connect. Existing PostgreSQL roles are not overwritten; check their passwords and grants." }
    }
    $r=Sql 'qor_app' 'qor_app_demo' $dbName @('-Atqc',"SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('users','products','customers','orders','order_items','security_log')")
    if (!$r.Ok -or $r.Text -ne '6') { throw 'Existing database does not have the expected QOR schema.' }
}
$transcript=$false; $launched=$null
try {
    Start-Transcript -Path (Join-Path $root 'startup.log') -Force | Out-Null; $transcript=$true
    if ($Stop) {
        $p=Own-Process
        if ($p) { Stop-Process -Id $p.Id; Write-Host "QOR Mobile on port $Port stopped." -ForegroundColor Green } else { Write-Host "No server from this folder on port $Port." }
        Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue; exit 0
    }
    Write-Host 'QOR Mobile - local Java + PostgreSQL (NO DOCKER)' -ForegroundColor Green
    if (!$ResetLogin) {
        $p=Own-Process
        if ($p -and (Test-Ready)) { Start-Process "${url}/?login=1"; Write-Host "Already running: $url"; exit 0 }
        if ($p) { throw 'QOR is already starting or failed. Run STOP-WINDOWS.bat and retry.' }
        if (Test-Port $Port) { throw "Port $Port is busy. Stop the other website or run START-8081.bat." }
        $env:JAVA_HOME=Find-Jdk
        $env:Path=(Join-Path $env:JAVA_HOME 'bin')+';'+$env:Path
        Write-Host "Java: $env:JAVA_HOME"
    }
    $pgBin=Find-PgBin; $script:psql=Join-Path $pgBin 'psql.exe'; $env:Path="$pgBin;"+$env:Path
    Write-Host "PostgreSQL: $pgBin (port $dbPort)"
    Start-PgIfNeeded
    if ($ResetLogin) {
        Write-Host 'Reset only manager and warehouse demo passwords; products/orders stay unchanged.'
        if ((Read-Host 'Type YES to confirm') -cne 'YES') { exit 0 }
        $password=Read-DbAdminPassword
        try { $r=Sql $dbAdmin $password $dbName @('-f',(Join-Path $root 'db\reset_demo_login.sql')); if (!$r.Ok) { throw 'Password reset failed.' } } finally { $password=$null }
        Write-Host 'Demo login passwords restored. Sign in again.' -ForegroundColor Green; exit 0
    }
    Prepare-Db
    $env:DB_URL="jdbc:postgresql://127.0.0.1:$dbPort/$dbName"
    $env:DB_APP_PASSWORD='qor_app_demo'; $env:DB_MANAGER_PASSWORD='qor_manager_demo'; $env:DB_WAREHOUSE_PASSWORD='qor_warehouse_demo'; $env:DB_BACKUP_PASSWORD='qor_backup_demo'
    $env:MANAGER_INIT_PASSWORD='QorManager2026!'; $env:WAREHOUSE_INIT_PASSWORD='QorWarehouse2026!'
    $env:PORT="$Port"; $env:SERVER_ADDRESS='127.0.0.1'; $env:COOKIE_SECURE='false'; $env:BACKUP_DIR=Join-Path $root 'backups'
    $newest=Get-ChildItem (Join-Path $root 'src') -File -Recurse | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if (!(Test-Path -LiteralPath $jar) -or (Get-Item -LiteralPath $jar).LastWriteTimeUtc -lt $newest.LastWriteTimeUtc -or (Get-Item -LiteralPath $jar).LastWriteTimeUtc -lt (Get-Item 'pom.xml').LastWriteTimeUtc) {
        $maven=Find-Maven
        Write-Host 'Building Java application. First build needs internet...'
        & $maven -B -ntp '-DskipTests' package
        if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $jar)) { throw 'Maven build failed. See errors above / startup.log.' }
    }
    $stdout=Join-Path $root "server-$Port.log"; $stderr=Join-Path $root "server-$Port-error.log"
    $java=Join-Path $env:JAVA_HOME 'bin\java.exe'
    $launched=Start-Process -FilePath $java -ArgumentList @('-jar',('"'+$jar+'"')) -WorkingDirectory $root -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
    Set-Content -LiteralPath $pidFile -Value $launched.Id -Encoding ASCII
    Write-Host "Waiting for Java at $url ..."
    $deadline=(Get-Date).AddMinutes(2)
    do { $launched.Refresh(); if ($launched.HasExited) { throw 'Java server exited. See server log below.' }; if (Test-Ready) { break }; Start-Sleep -Seconds 2 } while ((Get-Date) -lt $deadline)
    if (!(Test-Ready)) { throw 'Server did not become ready. See server log below.' }
    Write-Host "Ready: ${url}/?login=1" -ForegroundColor Green
    Write-Host 'Manager: manager / QorManager2026! | Warehouse: warehouse / QorWarehouse2026!'
    Start-Process "${url}/?login=1"
    exit 0
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    if ($launched) {
        $launched.Refresh(); if (!$launched.HasExited) { Stop-Process -Id $launched.Id -ErrorAction SilentlyContinue }
        Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
        foreach ($f in @($stdout,$stderr)) { if ($f -and (Test-Path -LiteralPath $f)) { Get-Content -LiteralPath $f -Tail 40 | Write-Host } }
    }
    exit 1
} finally { if ($transcript) { Stop-Transcript | Out-Null } }
