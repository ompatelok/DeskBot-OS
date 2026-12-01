param(
    [Parameter(Mandatory = $true)]
    [string]$BinPath,

    [string]$Hostname = "deskbot",
    [int]$OtaPort = 8266,
    [string]$Password = "",
    [string]$EspOtaScript = ""
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $BinPath)) {
    throw "Compiled .bin file not found: $BinPath"
}

function Resolve-DeskBotIp {
    param([string]$HostName, [int]$Port)

    # 1. Try mDNS / hostname resolution first
    try {
        $dnsEntry = [System.Net.Dns]::GetHostEntry("$HostName.local")
        $ipv4 = $dnsEntry.AddressList | Where-Object { $_.AddressFamily -eq "InterNetwork" } | Select-Object -First 1
        if ($ipv4) {
            return $ipv4.IPAddressToString
        }
    } catch {
    }

    # 2. Scan local IPv4 /24 subnets for open OTA TCP port (compatible with PS 5.1 and 7+)
    $localIps = Get-NetIPAddress -AddressFamily IPv4 |
        Where-Object {
            $_.IPAddress -notlike "127.*" -and
            $_.IPAddress -notlike "169.254.*" -and
            $_.PrefixOrigin -ne "WellKnown"
        }

    foreach ($nic in $localIps) {
        $parts = $nic.IPAddress.Split(".")
        $prefix = "$($parts[0]).$($parts[1]).$($parts[2])"

        $tasks = 1..254 | ForEach-Object {
            $ip = "$prefix.$_"
            $client = New-Object System.Net.Sockets.TcpClient
            $iar = $client.BeginConnect($ip, $Port, $null, $null)
            [PSCustomObject]@{
                Ip     = $ip
                Client = $client
                Handle = $iar
            }
        }

        try {
            foreach ($t in $tasks) {
                try {
                    if ($t.Handle.AsyncWaitHandle.WaitOne(80, $false) -and $t.Client.Connected) {
                        $t.Client.EndConnect($t.Handle)
                        return $t.Ip
                    }
                } catch {
                }
            }
        } finally {
            foreach ($t in $tasks) {
                $t.Client.Dispose()
            }
        }
    }

    return $null
}

if ([string]::IsNullOrWhiteSpace($EspOtaScript)) {
    $base = "$env:LOCALAPPDATA\Arduino15\packages\esp8266\hardware\esp8266"
    if (Test-Path -LiteralPath $base) {
        $found = Get-ChildItem -Path $base -Recurse -Filter "espota.py" -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) {
            $EspOtaScript = $found.FullName
        }
    }
}

if ([string]::IsNullOrWhiteSpace($EspOtaScript) -or -not (Test-Path -LiteralPath $EspOtaScript)) {
    throw "Could not find espota.py automatically. Pass -EspOtaScript <path-to-espota.py>."
}

Write-Host "[OTA] Discovering DeskBot ($Hostname) on local network..."
$targetIp = Resolve-DeskBotIp -HostName $Hostname -Port $OtaPort

if (-not $targetIp) {
    throw "DeskBot not found on port $OtaPort. Ensure PC and ESP8266 are on the same Wi-Fi network and OTA is active."
}

Write-Host "[OTA] Found DeskBot at ${targetIp}:$OtaPort"

$pythonCmd = Get-Command python -ErrorAction SilentlyContinue
if (-not $pythonCmd) {
    $pythonCmd = Get-Command python3 -ErrorAction SilentlyContinue
}
if (-not $pythonCmd) {
    throw "Python is required to run espota.py."
}

$otaArgs = @(
    $EspOtaScript,
    "-i", $targetIp,
    "-p", "$OtaPort",
    "-f", $BinPath
)
if (-not [string]::IsNullOrWhiteSpace($Password)) {
    $otaArgs += @("-a", $Password)
}

& $pythonCmd.Source @otaArgs
