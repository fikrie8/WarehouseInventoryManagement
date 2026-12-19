param(
    [string]$BaseUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"
Write-Host "Running API Rate Limit Smoke Test against $BaseUrl..."

for ($i = 1; $i -le 11; $i++) {
    $statusCode = 0
    try {
        $res = Invoke-WebRequest -Uri "$BaseUrl/login" `
            -Method POST `
            -ContentType "application/json" `
            -Headers @{ "X-Forwarded-For" = "10.99.99.1" } `
            -Body '{"username":"ci_probe","password":"wrong"}' `
            -UseBasicParsing
        $statusCode = $res.StatusCode
    } catch {
        if ($_.Exception.Response) {
            $statusCode = [int]$_.Exception.Response.StatusCode
        } else {
            Write-Error "Connection failed: $_"
            exit 1
        }
    }

    if ($i -le 10 -and $statusCode -eq 429) {
        Write-Error "FAIL: Blocked too early on attempt $i (expected <= 10 allowed)"
        exit 1
    }

    if ($i -eq 11 -and $statusCode -ne 429) {
        Write-Error "FAIL: Expected HTTP 429 on attempt 11, but got HTTP $statusCode"
        exit 1
    }

    Write-Host "Attempt $i -> HTTP $statusCode"
}

Write-Host "PASS: Rate limiter blocked the 11th request with HTTP 429!" -ForegroundColor Green
exit 0
