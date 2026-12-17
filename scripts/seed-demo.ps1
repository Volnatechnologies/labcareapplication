$ErrorActionPreference = 'Stop'
$suffix = Get-Random
$email = "demo-$suffix@example.com"
$registration = @{
    laboratoryName = "Fictional Demo Laboratory $suffix"
    branchName = "Demo Branch"
    ownerName = "Fictional Demo Owner"
    email = $email
    password = "StrongDemoPassword123!"
} | ConvertTo-Json

$auth = Invoke-RestMethod -Uri 'http://localhost:8080/api/public/register' -Method Post -ContentType 'application/json' -Body $registration
$headers = @{ Authorization = "Bearer $($auth.token)" }

$patient = Invoke-RestMethod -Uri 'http://localhost:8080/api/patients' -Method Post -Headers $headers -ContentType 'application/json' -Body (@{
    fullName='Fictional Demo Patient'
    dateOfBirth='1992-04-15'
    sex='F'
    phone='9990001111'
    email="patient-$suffix@example.com"
    address='Fictional demonstration address'
    consentGiven=$true
} | ConvertTo-Json)

$test = Invoke-RestMethod -Uri 'http://localhost:8080/api/tests' -Method Post -Headers $headers -ContentType 'application/json' -Body (@{
    code="DEMO-$suffix"
    name='Fictional Complete Blood Count'
    specimenType='Blood'
    turnaroundHours=24
    price=500
} | ConvertTo-Json)

$order = Invoke-RestMethod -Uri 'http://localhost:8080/api/orders' -Method Post -Headers $headers -ContentType 'application/json' -Body (@{
    patientId=$patient.id
    testIds=@($test.id)
    clinicalNotes='Fictional demonstration order'
} | ConvertTo-Json -Depth 5)

$payment = Invoke-RestMethod -Uri "http://localhost:8080/api/invoices/$($order.invoiceId)/payments" -Method Post -Headers $headers -ContentType 'application/json' -Body (@{
    amount=250
    method='CASH'
    reference="DEMO-$suffix"
} | ConvertTo-Json)

[pscustomobject]@{
    Environment='DEMO'
    Email=$email
    Password='StrongDemoPassword123!'
    TenantId=$auth.tenantId
    PatientId=$patient.id
    TestId=$test.id
    OrderId=$order.orderId
    InvoiceId=$order.invoiceId
    PaymentStatus=$payment.status
} | ConvertTo-Json
