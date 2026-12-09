# Two fixes to the jpackage MSI that Compose Desktop cannot express:
# 1. Korean display name. Start menu folder, shortcuts and "Installed apps" show the Korean name instead of
#    "DCCleaner Mobile". The install folder, exe name and UpgradeCode stay as they are, so in-app updates still
#    replace the same install (changing the package name could leave two apps installed).
#    jpackage builds the MSI with an English (1252) codepage, which cannot hold Korean, so the database is
#    switched to 949 first. That is only safe while every existing string is plain ASCII, which is checked.
# 2. A checked "open the app" box on the last screen (ExitDialog). Users often finish the installer and think
#    the app "didn't open"; with this, Finish starts it. The box only shows in the full UI. Silent installs
#    (msiexec /qn, used by in-app updates) never run it. The jpackage MSI uses WiX's WixUI_InstallDir, whose
#    ExitDialog already has a hidden "OptionalCheckBox"; setting WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT shows it.
# Korean text is built from code points so the script itself stays ASCII (Windows PowerShell 5 reads
# BOM-less files as ANSI).
param(
    [Parameter(Mandatory = $true)][string]$Msi,
    [string]$ExeName = "DCCleaner Mobile.exe",
    [string]$PackageName = "DCCleaner Mobile"
)
$ErrorActionPreference = "Stop"

function KoText([int[]]$codes) { -join ($codes | ForEach-Object { [char]$_ }) }
$DisplayName = KoText @(0xB514, 0xC2DC, 0xD074, 0xB9AC, 0xB108)    # app name in Korean
$Text = $DisplayName + " " + (KoText @(0xC5F4, 0xAE30))            # "<name> open"

# PowerShell wraps values kept in variables (strings from arrays, COM records) in PSObject. COM late binding
# rejects the wrapper with DISP_E_TYPEMISMATCH, so pass the underlying objects.
function Plain([object[]]$params) {
    if ($null -eq $params) { return $null }
    $out = New-Object 'object[]' $params.Count
    for ($i = 0; $i -lt $params.Count; $i++) {
        $p = $params[$i]
        $out[$i] = if ($null -eq $p) { $null } else { $p.PSObject.BaseObject }
    }
    return , $out
}
function Invoke($obj, [string]$name, [object[]]$params) {
    $obj = $obj.PSObject.BaseObject
    $obj.GetType().InvokeMember($name, [Reflection.BindingFlags]::InvokeMethod, $null, $obj, (Plain $params))
}
function Get-Prop($obj, [string]$name, [object[]]$params) {
    $obj = $obj.PSObject.BaseObject
    $obj.GetType().InvokeMember($name, [Reflection.BindingFlags]::GetProperty, $null, $obj, (Plain $params))
}
function Set-Prop($obj, [string]$name, [object[]]$params) {
    $obj = $obj.PSObject.BaseObject
    $obj.GetType().InvokeMember($name, [Reflection.BindingFlags]::SetProperty, $null, $obj, (Plain $params)) | Out-Null
}
# Runs SQL with ? parameters bound as strings (keeps Korean and quotes out of the SQL text).
function Exec($db, [string]$sql, [string[]]$values = @()) {
    $view = Invoke $db "OpenView" @($sql)
    if ($values.Count -gt 0) {
        $rec = Invoke $installer "CreateRecord" @($values.Count)
        for ($i = 0; $i -lt $values.Count; $i++) { Set-Prop $rec "StringData" @([int]($i + 1), [string]$values[$i]) }
        Invoke $view "Execute" @($rec) | Out-Null
    } else {
        Invoke $view "Execute" $null | Out-Null
    }
    Invoke $view "Close" $null | Out-Null
}
# Returns rows of the first $columns columns as strings.
function Query($db, [string]$sql, [int]$columns = 2) {
    $view = Invoke $db "OpenView" @($sql)
    Invoke $view "Execute" $null | Out-Null
    $rows = @()
    while ($true) {
        $rec = Invoke $view "Fetch" $null
        if ($rec -eq $null) { break }
        $row = @()
        for ($i = 1; $i -le $columns; $i++) { $row += (Get-Prop $rec "StringData" @($i)) }
        $rows += , $row
    }
    Invoke $view "Close" $null | Out-Null
    return , $rows
}
# "SHORT|Long name" -> keeps the 8.3 short part and swaps the long part.
function With-LongName([string]$value, [string]$long) {
    $bar = $value.IndexOf('|')
    if ($bar -lt 0) { throw "Expected 'short|long' file name, got '$value' in $path" }
    return $value.Substring(0, $bar + 1) + $long
}
function Long-Part([string]$value) {
    $bar = $value.IndexOf('|')
    if ($bar -lt 0) { return $value } else { return $value.Substring($bar + 1) }
}

$path = (Resolve-Path -LiteralPath $Msi).Path
$installer = New-Object -ComObject WindowsInstaller.Installer
$db = Invoke $installer "OpenDatabase" @($path, 1)  # 1 = msiOpenDatabaseModeTransact

# Fail the build instead of shipping a broken installer if the MSI layout is not what we expect.
if ((Query $db "SELECT ``Control``, ``Property`` FROM ``Control`` WHERE ``Dialog_``='ExitDialog' AND ``Control``='OptionalCheckBox'").Count -ne 1) {
    throw "ExitDialog/OptionalCheckBox not found in $path"
}
if ((Query $db "SELECT ``Directory``, ``Directory_Parent`` FROM ``Directory`` WHERE ``Directory``='INSTALLDIR'").Count -ne 1) {
    throw "INSTALLDIR not found in $path"
}
if ((Query $db "SELECT ``Action``, ``Type`` FROM ``CustomAction`` WHERE ``Action``='LaunchDcCleaner'").Count -ne 0) {
    Write-Host "Installer already patched: $path"
    exit 0
}

# --- 1. Korean display name ---
# Every table must be plain ASCII before the codepage changes, or existing text would be misread.
$work = Join-Path ([IO.Path]::GetTempPath()) ("msi-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $work | Out-Null
foreach ($t in (Query $db "SELECT ``Name`` FROM ``_Tables``" 1)) { Invoke $db "Export" @([string]$t[0], [string]$work, ([string]$t[0] + ".idt")) | Out-Null }
foreach ($f in Get-ChildItem -LiteralPath $work -Filter *.idt) {
    foreach ($b in [IO.File]::ReadAllBytes($f.FullName)) {
        if ($b -gt 127) { throw "Non-ASCII text in table $($f.BaseName) of $path; cannot switch codepage safely" }
    }
}
[IO.File]::WriteAllText((Join-Path $work "_ForceCodepage.idt"), "`r`n`r`n949`t_ForceCodepage`r`n", [Text.Encoding]::ASCII)
Invoke $db "Import" @([string]$work, "_ForceCodepage.idt") | Out-Null

Exec $db "UPDATE ``Property`` SET ``Value``=? WHERE ``Property``='ProductName'" @($DisplayName)

$renamed = 0
foreach ($s in (Query $db "SELECT ``Shortcut``, ``Name`` FROM ``Shortcut``")) {
    if ((Long-Part $s[1]) -ne $PackageName) { continue }
    Exec $db "UPDATE ``Shortcut`` SET ``Name``=? WHERE ``Shortcut``=?" @((With-LongName $s[1] $DisplayName), $s[0])
    $renamed++
}
if ($renamed -lt 1) { throw "No '$PackageName' shortcut found in $path" }
# Start menu folder (menuGroup). The install folder (INSTALLDIR) is deliberately left alone.
$menus = 0
foreach ($d in (Query $db "SELECT ``Directory``, ``DefaultDir`` FROM ``Directory`` WHERE ``Directory_Parent``='ProgramMenuFolder'")) {
    if ((Long-Part $d[1]) -ne $PackageName) { continue }
    Exec $db "UPDATE ``Directory`` SET ``DefaultDir``=? WHERE ``Directory``=?" @((With-LongName $d[1] $DisplayName), $d[0])
    $menus++
}
if ($menus -lt 1) { throw "No '$PackageName' start menu folder found in $path" }

# --- 2. Launch checkbox ---
Exec $db "INSERT INTO ``Property`` (``Property``, ``Value``) VALUES ('WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT', ?)" @($Text)
Exec $db "INSERT INTO ``Property`` (``Property``, ``Value``) VALUES ('WIXUI_EXITDIALOGOPTIONALCHECKBOX', '1')"
# Type 226 = 34 (exe in a directory) + 64 (ignore exit code) + 128 (don't wait): start the installed app and finish.
Exec $db "INSERT INTO ``CustomAction`` (``Action``, ``Type``, ``Source``, ``Target``) VALUES ('LaunchDcCleaner', 226, 'INSTALLDIR', '`"[INSTALLDIR]$ExeName`"')"

# Run it from the Finish button before the dialog closes (EndDialog has the highest ordering).
$finish = Query $db "SELECT ``Event``, ``Ordering`` FROM ``ControlEvent`` WHERE ``Dialog_``='ExitDialog' AND ``Control_``='Finish'"
$end = ($finish | Where-Object { $_[0] -eq 'EndDialog' } | ForEach-Object { [int]$_[1] } | Select-Object -First 1)
if (-not $end) { throw "ExitDialog Finish/EndDialog not found in $path" }
$order = [Math]::Max(1, $end - 1)
Exec $db "INSERT INTO ``ControlEvent`` (``Dialog_``, ``Control_``, ``Event``, ``Argument``, ``Condition``, ``Ordering``) VALUES ('ExitDialog', 'Finish', 'DoAction', 'LaunchDcCleaner', 'WIXUI_EXITDIALOGOPTIONALCHECKBOX = 1 AND NOT Installed', $order)"

Invoke $db "Commit" $null | Out-Null
[void][Runtime.InteropServices.Marshal]::ReleaseComObject($db)
# Views and records made above still hold the database until collected; release them before reopening.
[GC]::Collect(); [GC]::WaitForPendingFinalizers()

# Read back what an installed user will see, so a silent failure shows up in the build log.
$check = Invoke $installer "OpenDatabase" @($path, 0)  # 0 = read-only
$product = (Query $check "SELECT ``Value`` FROM ``Property`` WHERE ``Property``='ProductName'" 1)[0][0]
if ($product -ne $DisplayName) { throw "ProductName is '$product' after patching $path" }
foreach ($s in (Query $check "SELECT ``Name`` FROM ``Shortcut``" 1)) {
    if ((Long-Part $s[0]) -eq $PackageName) { throw "A shortcut is still named '$PackageName' in $path" }
}
foreach ($d in (Query $check "SELECT ``DefaultDir`` FROM ``Directory`` WHERE ``Directory_Parent``='ProgramMenuFolder'" 1)) {
    if ((Long-Part $d[0]) -eq $PackageName) { throw "The start menu folder is still named '$PackageName' in $path" }
}
[void][Runtime.InteropServices.Marshal]::ReleaseComObject($check)
Write-Host "Patched $path (Korean name, launch checkbox; Finish ordering $order, EndDialog $end)"
