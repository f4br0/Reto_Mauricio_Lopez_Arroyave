param(
    [string]$Cliente = "C-501",
    [string]$Secreto = $(if ($env:JWT_SECRET) { $env:JWT_SECRET } else { "dev-only-secret-change-me-0123456789abcdef" }),
    [int]$MinutosVigencia = 60
)

# Genera un JWT HS256 de desarrollo con sub = id del cliente. No usar en producción.
function ConvertTo-Base64Url([byte[]]$bytes) {
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

$exp = [DateTimeOffset]::UtcNow.AddMinutes($MinutosVigencia).ToUnixTimeSeconds()
$cabecera = ConvertTo-Base64Url ([Text.Encoding]::UTF8.GetBytes('{"alg":"HS256","typ":"JWT"}'))
$cuerpo = ConvertTo-Base64Url ([Text.Encoding]::UTF8.GetBytes("{`"sub`":`"$Cliente`",`"exp`":$exp}"))
$hmac = New-Object Security.Cryptography.HMACSHA256 (, [Text.Encoding]::UTF8.GetBytes($Secreto))
$firma = ConvertTo-Base64Url ($hmac.ComputeHash([Text.Encoding]::UTF8.GetBytes("$cabecera.$cuerpo")))
"$cabecera.$cuerpo.$firma"
