param(
    [string]$Image = 'earthquake-notification:local',
    [ValidateRange(1024, 65535)][int]$Port = 9090,
    [ValidateRange(1024, 65535)][int]$HostPort = 18080
)

$ErrorActionPreference = 'Stop'
$containerName = 'earthquake-smoke-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$started = $false

try {
    docker run --detach --name $containerName --memory 512m --memory-swap 512m --cpus 1 `
        --publish "127.0.0.1:${HostPort}:${Port}" --env "PORT=$Port" `
        --env SPRING_PROFILES_ACTIVE=test $Image
    if ($LASTEXITCODE -ne 0) { throw 'Container could not start.' }
    $started = $true
    $timer = [System.Diagnostics.Stopwatch]::StartNew()
    $healthy = $false
    while ($timer.Elapsed.TotalSeconds -lt 90) {
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$HostPort/actuator/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { $healthy = $true; break }
        } catch {
            # The server is not ready yet; retry only until the deadline above.
        }
        $running = docker inspect --format '{{.State.Running}}' $containerName
        if ($LASTEXITCODE -ne 0 -or $running -ne 'true') { throw 'Container exited before becoming healthy.' }
        Start-Sleep -Seconds 1
    }
    if (-not $healthy) { throw 'Health did not become UP within 90 seconds.' }
    Write-Output ('Host health: UP; readiness observed after {0:N2}s (local, not Cloud Run cold start)' -f $timer.Elapsed.TotalSeconds)

    $uid = docker exec $containerName id -u
    if ($LASTEXITCODE -ne 0 -or $uid -ne '10001') { throw 'Expected non-root UID 10001.' }
    Write-Output "Runtime UID: $uid"

    # Send HTTP using bash built-ins; no curl installation is needed in the image.
    $probe = 'exec 3<>/dev/tcp/127.0.0.1/' + $Port + '; printf ''GET /actuator/health HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n'' >&3; cat <&3'
    $internalHealth = docker exec $containerName bash -c $probe
    if ($LASTEXITCODE -ne 0 -or ($internalHealth -join "`n") -notmatch '"status":"UP"') {
        throw 'Health request from inside the container failed.'
    }
    Write-Output 'Internal health: UP'

    $appFiles = @(docker exec $containerName ls -A /app)
    if ($LASTEXITCODE -ne 0 -or $appFiles.Count -ne 1 -or $appFiles[0] -ne 'app.jar') {
        throw 'Expected only the application JAR under /app.'
    }
    docker exec $containerName sh -c 'test ! -e /workspace && test ! -e /root/.m2 && test ! -e /app/.env'
    if ($LASTEXITCODE -ne 0) { throw 'Build files or environment file found in runtime image.' }
    Write-Output 'Runtime layout: app.jar only; no build workspace or Maven cache'
    docker stats --no-stream --format '{{.MemUsage}}' $containerName
} finally {
    if ($started) {
        docker logs $containerName
        docker stop --time 10 $containerName | Out-Null
        docker rm $containerName | Out-Null
    }
}
