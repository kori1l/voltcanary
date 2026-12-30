# The helper owns the OS lock until the enclosing script closes its input pipe.
function Enter-VoltCanaryLease {
    param([string] $Purpose)
    $helper = Join-Path $PSScriptRoot '../docker_lease.py'
    $python = if ($env:OS -eq 'Windows_NT') { 'python' } else { 'python3' }
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo.FileName = $python
    $process.StartInfo.Arguments = "-u `"$helper`" hold --purpose `"$Purpose`""
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.CreateNoWindow = $true
    $process.StartInfo.RedirectStandardInput = $true
    $process.StartInfo.RedirectStandardOutput = $true
    $previous = @{}
    try {
        [void]$process.Start()
        $line = $process.StandardOutput.ReadLine()
        if (!$line) { throw 'Docker lease unavailable' }
        $values = ConvertFrom-Json -InputObject $line
        foreach ($property in $values.PSObject.Properties) {
            $previous[$property.Name] = [Environment]::GetEnvironmentVariable($property.Name)
            [Environment]::SetEnvironmentVariable($property.Name, $property.Value)
        }
        return @{ Process = $process; Previous = $previous }
    } catch {
        $process.Dispose()
        throw
    }
}

function Exit-VoltCanaryLease {
    param($Lease)
    if (!$Lease) { return }
    foreach ($name in $Lease.Previous.Keys) {
        [Environment]::SetEnvironmentVariable($name, $Lease.Previous[$name])
    }
    $Lease.Process.StandardInput.Close()
    $Lease.Process.WaitForExit()
    $Lease.Process.Dispose()
}
