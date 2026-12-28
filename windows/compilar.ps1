# Gera windows/Etiquetas.exe com o compilador que ja vem no Windows.
$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
& $csc /nologo /target:winexe /optimize /out:"$PSScriptRoot\Etiquetas.exe" /win32icon:"$PSScriptRoot\icone.ico" `
    /resource:"$PSScriptRoot\..\web\index.html,index.html" /reference:System.Windows.Forms.dll "$PSScriptRoot\Etiquetas.cs"
exit $LASTEXITCODE
