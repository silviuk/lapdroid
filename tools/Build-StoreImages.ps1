# Use actual 800 x 724 app captures with the default server role and logging off.
# Check both raw images for device or log data before running this script.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path $PSScriptRoot -Parent
$folder = Join-Path $root 'store/Screenshots'
$shots = foreach ($name in 'controls','diagnostics') {
    $app = [Drawing.Image]::FromFile("$root/.build/$name-raw.png")
    if ($app.Width -ne 800 -or $app.Height -ne 724) { throw 'Unexpected app dimensions' }
    $canvas = [Drawing.Bitmap]::new(1600,1000)
    $g = [Drawing.Graphics]::FromImage($canvas)
    $g.Clear([Drawing.Color]::FromArgb(234,243,250))
    $g.TextRenderingHint = 'AntiAliasGridFit'
    function DrawCaption($line,$size,$y,$color,$face='Segoe UI') {
        $font = [Drawing.Font]::new($face,[single]$size,[Drawing.GraphicsUnit]::Pixel)
        $brush = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($color))
        $g.DrawString($line,$font,$brush,82,$y)
        $font.Dispose()
        $brush.Dispose()
    }
    DrawCaption 'LAPDROID     /     BLUETOOTH' 24 174 '#146398' 'Segoe UI Semibold'
    if ($name -eq 'controls') {
        DrawCaption "Choose which device`nto control." 54 262 '#132D46' 'Segoe UI Semibold'
        DrawCaption "Type on your PC from Android.`nDraw with a stylus or turn your`nphone into a touchpad." 30 460 '#38566B'
        $description = 'Home with Bluetooth pairing, direction controls and phone actions.'
    } else {
        DrawCaption "Check your`nconnection." 54 262 '#132D46' 'Segoe UI Semibold'
        DrawCaption "Turn on diagnostics when needed.`nReview the log before sharing it,`nthen clear it with one click." 30 460 '#38566B'
        $description = 'Logs with optional diagnostic logging turned off and a cleared buffer.'
    }
    DrawCaption "Requires the separate Android companion.`nFeatures depend on the edition installed." 22 768 '#38566B'
    $g.DrawImage($app,[Drawing.Rectangle]::new(728,158,784,685),8,31,784,685,[Drawing.GraphicsUnit]::Pixel)
    $path = "$folder/$name.png"
    $canvas.Save($path,[Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose()
    $app.Dispose()
    $canvas.Dispose()
    [ordered]@{fileName="$name.png";description=$description;sha256=(Get-FileHash $path).Hash.ToLowerInvariant()}
}
[ordered]@{version='0.4.0';language='en-us';screenshots=$shots} | ConvertTo-Json -Depth 4 | Set-Content "$folder/screenshots.json" -Encoding utf8
