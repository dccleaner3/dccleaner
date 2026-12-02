# Adds a checked "Launch DCCleaner Mobile" box to the MSI's last screen (ExitDialog).
# Users often finish the installer and think the app "didn't open"; with this, Finish starts it.
# The box only shows in the full UI. Silent installs (msiexec /qn, used by in-app updates) never run it.
# The jpackage MSI uses WiX's WixUI_InstallDir, whose ExitDialog already has a hidden "OptionalCheckBox";
# setting WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT shows it. We add the launch action behind the Finish button.
param(
    [Parameter(Mandatory = $true)][string]$Msi,
    [string]$ExeName = "DCCleaner Mobile.exe",
    [string]$Text = "Launch DCCleaner Mobile"
)
$ErrorActionPreference = "Stop"

function Invoke($obj, [string]$name, [object[]]$params) {
    $obj.GetType().InvokeMember($name, [Reflection.BindingFlags]::InvokeMethod, $null, $obj, $params)
}
function Get-Prop($obj, [string]$name, [object[]]$params) {
    $obj.GetType().InvokeMember($name, [Reflection.BindingFlags]::GetProperty, $null, $obj, $params)
}
function Exec($db, [string]$sql) {
    $view = Invoke $db "OpenView" @($sql)
    Invoke $view "Execute" $null | Out-Null
    Invoke $view "Close" $null | Out-Null
}
function Query($db, [string]$sql) {
    $view = Invoke $db "OpenView" @($sql)
    Invoke $view "Execute" $null | Out-Null
    $rows = @()
    while ($true) {
        $rec = Invoke $view "Fetch" $null
        if ($rec -eq $null) { break }
        $rows += , @((Get-Prop $rec "StringData" @(1)), (Get-Prop $rec "StringData" @(2)))
    }
    Invoke $view "Close" $null | Out-Null
    return , $rows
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
    Write-Host "Launch checkbox already added to $path"
    exit 0
}

Exec $db "INSERT INTO ``Property`` (``Property``, ``Value``) VALUES ('WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT', '$Text')"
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
Write-Host "Added launch checkbox to $path (Finish ordering $order, EndDialog $end)"
