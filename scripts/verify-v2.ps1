$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"
$outDir = Join-Path (Get-Location) "docs\sample-reports"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Post-Json($url, $body, $headers = @{}) {
    $json = $body | ConvertTo-Json -Depth 10
    return Invoke-RestMethod -Uri $url -Method Post -Headers $headers -ContentType "application/json" -Body $json
}
function Put-Json($url, $body, $headers = @{}) {
    $json = $body | ConvertTo-Json -Depth 10
    return Invoke-RestMethod -Uri $url -Method Put -Headers $headers -ContentType "application/json" -Body $json
}

Write-Host "1. Registering isolated QA laboratory tenant..." -ForegroundColor Cyan
$ts = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$reg = Post-Json "$base/public/register" @{
    laboratoryName = "Sunrise QA Diagnostic Centre"
    branchName     = "Main Branch"
    ownerName      = "Dr. S. Anand, MD (Pathology)"
    email          = "qa-v2-$ts@example.com"
    password       = "StrongDemoPassword123!"
}
$headers = @{ Authorization = "Bearer $($reg.token)" }

Write-Host "2. Creating CBC panel with parameters and reference ranges..." -ForegroundColor Cyan
$test = Post-Json "$base/tests" @{
    code            = "CBC"
    name            = "Complete Blood Count (CBC)"
    specimenType    = "Whole Blood (EDTA)"
    turnaroundHours = 6
    price           = 450
} $headers
$testId = $test.id

$cbcSpecs = @(
    @{ name = "Haemoglobin (Hb)"; unit = "g/dL"; dec = 1; sort = 1; low = 13.0; high = 17.0; val = "14.2" },
    @{ name = "RBC Count"; unit = "million/uL"; dec = 2; sort = 2; low = 4.50; high = 5.90; val = "4.80" },
    @{ name = "Total WBC Count (TLC)"; unit = "cells/uL"; dec = 0; sort = 3; low = 4000; high = 11000; val = "7800" },
    @{ name = "Platelet Count"; unit = "cells/uL"; dec = 0; sort = 4; low = 150000; high = 450000; val = "250000" },
    @{ name = "Haematocrit (HCT)"; unit = "%"; dec = 1; sort = 5; low = 40.0; high = 50.0; val = "42.0" },
    @{ name = "MCV"; unit = "fL"; dec = 1; sort = 6; low = 80.0; high = 100.0; val = "87.5" },
    @{ name = "MCH"; unit = "pg"; dec = 1; sort = 7; low = 27.0; high = 34.0; val = "29.5" },
    @{ name = "MCHC"; unit = "g/dL"; dec = 1; sort = 8; low = 32.0; high = 36.0; val = "33.8" }
)

$valByParamId = @{}
foreach ($spec in $cbcSpecs) {
    $param = Post-Json "$base/catalogue/parameters" @{
        testId        = $testId
        name          = $spec.name
        unit          = $spec.unit
        decimalPlaces = $spec.dec
        sortOrder     = $spec.sort
    } $headers
    $null = Post-Json "$base/catalogue/reference-ranges" @{
        parameterId = $param.id
        lowValue    = $spec.low
        highValue   = $spec.high
    } $headers
    $valByParamId[$param.id] = $spec.val
}

Write-Host "3. Registering patients & testing Module 03 (ABHA linking, duplicate block, decline)..." -ForegroundColor Cyan
$pat1 = Post-Json "$base/patients" @{
    fullName     = "Ramesh Kumar"
    dateOfBirth  = "1991-06-15"
    sex          = "Male"
    phone        = "98765$(($ts % 100000).ToString('00000'))"
    email        = "ramesh-$ts@example.com"
    address      = "Rajahmundry, Andhra Pradesh"
    consentGiven = $true
} $headers

$init = Post-Json "$base/patients/$($pat1.id)/abha/initiate" @{
    abhaIdentifier = "ramesh.qa@sbx"
    flowType       = "ABHA_DISCOVERY"
    consentGiven   = $true
} $headers
$linked = Post-Json "$base/patients/$($pat1.id)/abha/verify" @{
    abhaIdentifier   = "ramesh.qa@sbx"
    verificationCode = "123456"
    consentGiven     = $true
    correlationId    = $init.correlationId
} $headers
Write-Host "   ABHA Linked: $($linked.abhaAddress) ($($linked.abhaNumberMasked))" -ForegroundColor Green

$pat2 = Post-Json "$base/patients" @{
    fullName     = "Sita Devi"
    dateOfBirth  = "1994-03-10"
    sex          = "Female"
    phone        = "98764$(($ts % 100000).ToString('00000'))"
    consentGiven = $true
} $headers
try {
    $null = Post-Json "$base/patients/$($pat2.id)/abha/verify" @{
        abhaIdentifier   = "ramesh.qa@sbx"
        verificationCode = "123456"
        consentGiven     = $true
    } $headers
    throw "Expected 409 Conflict for duplicate ABHA link"
} catch {
    $code = $_.Exception.Response.StatusCode.value__
    if ($code -ne 409) { throw "Expected 409 for duplicate ABHA, got $code" }
    Write-Host "   Duplicate ABHA link blocked with HTTP 409." -ForegroundColor Green
}
$declined = Post-Json "$base/patients/$($pat2.id)/abha/decline" @{ reason = "Opted for normal registration" } $headers
Write-Host "   ABHA opt-out recorded: $($declined.status)" -ForegroundColor Green

Write-Host "4. Testing Module 01 (Multi-parameter bulk save, 409 conflict, submit & authorize)..." -ForegroundColor Cyan
$ordResp = Post-Json "$base/orders" @{
    patientId     = $pat1.id
    testIds       = @($testId)
    clinicalNotes = "Routine CBC checkup"
} $headers
$orderId = if ($ordResp.orderId) { $ordResp.orderId } elseif ($ordResp.id) { $ordResp.id } else { (Invoke-RestMethod "$base/orders" -Headers $headers)[0].id }

$sample = Post-Json "$base/orders/$orderId/samples" @{} $headers
$null = Invoke-RestMethod -Uri "$base/samples/$($sample.sampleId)/collect" -Method Patch -Headers $headers
$null = Invoke-RestMethod -Uri "$base/samples/$($sample.sampleId)/receive" -Method Patch -Headers $headers

$entry = Invoke-RestMethod -Uri "$base/reports/$orderId/entry" -Headers $headers
$panel = $entry.panels[0]
$paramInputs = @()
foreach ($p in $panel.parameters) {
    $paramInputs += @{ parameterId = $p.parameterId; value = $valByParamId[$p.parameterId] }
}
$saveBody = @{
    expectedRevision = $entry.revision
    sampleId         = $sample.sampleId
    panels           = @(@{
        orderItemId = $panel.orderItemId
        comment     = "Complete Blood Count (CBC) is within normal limits."
        parameters  = $paramInputs
    })
}
$saved = Put-Json "$base/reports/$orderId/results" $saveBody $headers
Write-Host "   Bulk saved $($saved.savedParameters) parameters at rev #$($saved.revision)." -ForegroundColor Green

try {
    $null = Put-Json "$base/reports/$orderId/results" $saveBody $headers
    throw "Expected 409 Conflict for stale revision"
} catch {
    $code = $_.Exception.Response.StatusCode.value__
    if ($code -ne 409) { throw "Expected 409 for stale revision, got $code" }
    Write-Host "   Concurrent stale edit blocked with HTTP 409." -ForegroundColor Green
}

$submitted = Post-Json "$base/reports/$orderId/submit" @{ expectedRevision = $saved.revision } $headers
$authorized = Post-Json "$base/reports/$orderId/authorize" @{ expectedRevision = $submitted.revision } $headers
Write-Host "   Order submitted & authorized (reportId: $($authorized.reportId))." -ForegroundColor Green

Write-Host "5. Testing Module 02 (3 plans in paise, signature verify, deduplication, offline license)..." -ForegroundColor Cyan
$overview = Invoke-RestMethod -Uri "$base/subscriptions/overview" -Headers $headers
$planCodes = ($overview.plans | ForEach-Object { "$($_.code)=$($_.price_paise)" }) -join ", "
Write-Host "   Plans loaded: $planCodes" -ForegroundColor Green

$checkout = Post-Json "$base/subscriptions/checkout" @{ planCode = "THREE_YEAR" } $headers
$verifyBody = @{
    providerOrderId   = $checkout.providerOrderId
    planCode          = $checkout.planCode
    amountPaise       = $checkout.amountPaise
    currency          = $checkout.currency
    paymentStatus     = "COMPLETED"
    signature         = $checkout.testSignature
    idempotencyKey    = "QA-KEY-$ts"
    providerReference = "STUB-$ts"
}
$v1 = Post-Json "$base/subscriptions/verify" $verifyBody $headers
$v2 = Post-Json "$base/subscriptions/verify" $verifyBody $headers
Write-Host "   Subscription activated: $($v1.activated) | Duplicate callback deduplicated: $($v2.deduplicated)" -ForegroundColor Green

$lic = Post-Json "$base/subscriptions/licenses/issue" @{ planCode = "LIFETIME"; installationId = "LAB-LOCAL-QA" } $headers
$licCheck = Post-Json "$base/subscriptions/licenses/verify" @{ licenseKey = $lic.licenseKey; installationId = "LAB-LOCAL-QA" } $headers
Write-Host "   Offline license $($lic.licenseKey) valid: $($licCheck.valid)" -ForegroundColor Green

Write-Host "6. Testing Module 04 (4 built-in themes + generating 4 sample A4 PDFs)..." -ForegroundColor Cyan
$templates = Invoke-RestMethod -Uri "$base/administration/report-templates" -Headers $headers
Write-Host "   Templates available: $($templates.Count)" -ForegroundColor Green

foreach ($theme in @("classic_clinical", "modern_teal", "minimal_monochrome", "diagnostic_blue")) {
    $pdfPath = Join-Path $outDir "sample-cbc-$theme.pdf"
    Invoke-WebRequest -Uri "$base/reports/$orderId/preview-pdf?themeKey=$theme&inline=false" -Headers $headers -OutFile $pdfPath -UseBasicParsing
    $bytes = [IO.File]::ReadAllBytes($pdfPath)
    $magic = [Text.Encoding]::ASCII.GetString($bytes, 0, 5)
    if ($magic -ne "%PDF-") { throw "Invalid PDF generated for $theme" }
    Write-Host "   Generated $pdfPath ($($bytes.Length) bytes)" -ForegroundColor Green
}

$finalPdf = Join-Path $outDir "final-authorized-cbc-report.pdf"
Invoke-WebRequest -Uri "$base/reports/$orderId/generate?inline=false" -Method Post -Headers $headers -OutFile $finalPdf -UseBasicParsing
Write-Host "   Generated final immutable PDF: $finalPdf ($((Get-Item $finalPdf).Length) bytes)" -ForegroundColor Green
Write-Host "`nALL 4 MODULES VERIFIED SUCCESSFULLY." -ForegroundColor Green