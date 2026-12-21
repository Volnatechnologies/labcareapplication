import { expect, test } from '@playwright/test'
import { mkdir, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'

const appUrl = 'http://localhost:3000'

test('owner configures a template and completes a demo result-to-PDF workflow', async ({ page, request }) => {
  test.setTimeout(180_000)
  const screenshotDirectory = resolve(process.cwd(), '..', 'docs', 'screenshots')
  const reportDirectory = resolve(process.cwd(), '..', 'docs', 'sample-reports')
  await Promise.all([
    mkdir(screenshotDirectory, { recursive: true }),
    mkdir(reportDirectory, { recursive: true }),
  ])

  const email = `clinical-demo-${Date.now()}@example.com`
  const registration = await request.post(`${appUrl}/api/public/register`, {
    data: {
      laboratoryName: 'Fictional Clinical Demo Laboratory',
      branchName: 'Demo Branch',
      ownerName: 'Fictional Demo Owner',
      email,
      password: 'StrongDemoPassword123!',
    },
  })
  expect(registration.ok()).toBeTruthy()
  const credentials = await registration.json() as { token: string; refreshToken: string }
  await page.addInitScript(({ token, refreshToken, name }) => {
    localStorage.setItem('labcare_token', token)
    localStorage.setItem('labcare_refresh', refreshToken)
    localStorage.setItem('labcare_name', name)
  }, { ...credentials, name: 'Fictional Demo Owner' })

  await page.goto('/tests')
  const testName = 'Fictional QA Panel'
  await page.getByRole('button', { name: 'Add test', exact: true }).first().click()
  await page.getByLabel('Test code').fill('FQA-PANEL')
  await page.getByLabel('Test name').fill(testName)
  await page.getByLabel('Specimen').fill('Demo sample')
  await page.getByLabel('Turnaround hours').fill('24')
  await page.getByLabel('Price').fill('100')
  await page.getByRole('button', { name: 'Save record' }).click()
  await expect(page.getByText(testName, { exact: true })).toBeVisible()

  await page.getByRole('combobox', { name: 'Test' }).click()
  await page.getByRole('option', { name: new RegExp(testName) }).click()
  for (const [name, unit, low, high] of [
    ['Fictional marker A', 'demo-units', '1', '10'],
    ['Fictional marker B', 'demo-units', '5', '20'],
  ]) {
    await page.getByLabel('Parameter name').fill(name)
    await page.getByLabel('Unit').fill(unit)
    await page.getByLabel('Range lower bound').fill(low)
    await page.getByLabel('Range upper bound').fill(high)
    await page.getByRole('button', { name: 'Add parameter' }).click()
    await expect(page.getByText('Parameter saved.', { exact: false })).toBeVisible()
  }
  await page.screenshot({
    path: resolve(screenshotDirectory, 'clinical-test-parameters-1366x768.png'),
    fullPage: false,
  })

  await page.goto('/report-designer')
  await page.getByLabel('Template name').fill('Fictional QA report - teal')
  await page.getByLabel('Department').fill('Demonstration only')
  await page.getByLabel('Font family').click()
  await page.getByRole('option', { name: 'Times' }).click()
  await page.getByLabel('Font size').fill('10')
  await page.getByLabel('Accent colour').fill('#167B75')
  await page.getByLabel('Table header').fill('#304A5E')
  await page.getByLabel('Top').fill('15')
  await page.getByRole('spinbutton', { name: 'Right' }).fill('15')
  await page.getByLabel('Bottom').fill('15')
  await page.getByLabel('Left').fill('15')
  await page.getByLabel('Patient detail columns').click()
  await page.getByRole('option', { name: 'Two columns' }).click()
  await page.getByLabel('Report header text').fill('DEMO ONLY - NOT FOR CLINICAL USE')
  await page.getByLabel('Report footer text').fill('Fictional QA demonstration report')
  await page.getByLabel('Signature alignment').click()
  await page.getByRole('option', { name: 'Center' }).click()

  const logoData = await page.evaluate(() => {
    const canvas = document.createElement('canvas')
    canvas.width = 220
    canvas.height = 64
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Canvas is unavailable')
    context.fillStyle = '#167B75'
    context.fillRect(0, 0, 64, 64)
    context.fillStyle = '#FFFFFF'
    context.font = 'bold 28px sans-serif'
    context.fillText('VL', 12, 42)
    context.fillStyle = '#18324A'
    context.font = 'bold 16px sans-serif'
    context.fillText('VOLNA LABCARE', 74, 38)
    return canvas.toDataURL('image/png').split(',')[1]
  })
  await page.locator('input[type="file"]').setInputFiles({
    name: 'fictional-demo-logo.png',
    mimeType: 'image/png',
    buffer: Buffer.from(logoData, 'base64'),
  })
  await expect(page.getByAltText('Laboratory logo')).toBeVisible()
  await page.getByRole('button', { name: 'Save template' }).click()
  await expect(page.getByText('Report template saved to PostgreSQL.')).toBeVisible()
  await page.getByRole('button', { name: 'Create another template' }).click()
  await page.getByLabel('Template name').fill('Fictional QA report - classic')
  await page.getByRole('button', { name: 'Save template' }).click()
  await expect(page.getByText('Fictional QA report - classic', { exact: true }).first()).toBeVisible()
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.screenshot({
    path: resolve(screenshotDirectory, 'report-designer-1366x768.png'),
    fullPage: false,
  })

  const patientName = 'Fictional QA Patient'
  await page.goto('/patients')
  await page.getByRole('button', { name: 'Register patient' }).first().click()
  await page.getByLabel('Full name').fill(patientName)
  await page.getByLabel('Phone number').fill(`555${String(Date.now()).slice(-7)}`)
  await page.getByLabel('Sex').fill('F')
  await page.getByLabel('Date of birth').fill('1990-01-01')
  await page.screenshot({
    path: resolve(screenshotDirectory, 'patient-registration-form-1366x768.png'),
    fullPage: false,
  })
  await page.getByRole('button', { name: 'Save record' }).click()
  await expect(page.getByText(patientName, { exact: true })).toBeVisible()

  await page.goto('/orders')
  await page.getByRole('button', { name: 'New test order' }).click()
  await page.getByRole('combobox', { name: 'Patient' }).click()
  await page.getByRole('option', { name: new RegExp(patientName) }).click()
  await page.locator('.selection-card').filter({ hasText: testName }).click()
  await page.screenshot({
    path: resolve(screenshotDirectory, 'test-order-form-1366x768.png'),
    fullPage: false,
  })
  await page.getByRole('button', { name: 'Create order and invoice' }).click()
  const orderRow = page.getByRole('row').filter({ hasText: patientName })
  await expect(orderRow).toBeVisible()
  await Promise.all([
    page.waitForResponse(res => res.url().includes('/samples') && res.request().method() === 'POST' && res.ok()),
    orderRow.getByRole('button', { name: 'Generate sample' }).click(),
  ])

  await page.goto('/samples')
  const sampleRow = page.getByRole('row').filter({ hasText: /BAR-/ })
  await expect(sampleRow.getByRole('button', { name: 'Mark collected' })).toBeVisible()
  await sampleRow.getByRole('button', { name: 'Mark collected' }).click()
  await expect(sampleRow.getByRole('button', { name: 'Receive in lab' })).toBeVisible()
  await sampleRow.getByRole('button', { name: 'Receive in lab' }).click()
  await expect(sampleRow.getByText('RECEIVED')).toBeVisible()
  await page.screenshot({
    path: resolve(screenshotDirectory, 'sample-received-1366x768.png'),
    fullPage: false,
  })

  await page.goto('/results')
  await page.getByRole('combobox', { name: 'Patient / order / test' }).click()
  await page.getByRole('option', { name: new RegExp(`${patientName}.*${testName}`) }).click()
  await expect(page.getByLabel('Numeric').first()).toBeVisible()
  await page.getByLabel('Numeric').nth(0).fill('5.2')
  await page.getByLabel('Numeric').nth(1).fill('11.4')
  await page.getByLabel('Professional comment').fill('Fictional values for software verification only.')
  await page.getByRole('button', { name: 'Save draft' }).click()
  await expect(page.getByRole('button', { name: 'Submit for review' })).toBeEnabled()
  await page.screenshot({
    path: resolve(screenshotDirectory, 'clinical-result-entry-1366x768.png'),
    fullPage: false,
  })
  await page.getByRole('button', { name: 'Submit for review' }).click()
  await page.getByRole('button', { name: 'Approve result' }).click()
  await page.getByRole('button', { name: 'Authorize result' }).click()
  await expect(page.getByRole('button', { name: 'Authorize result' })).toHaveCount(0)

  const token = credentials.token
  const headers = { Authorization: `Bearer ${token}` }
  const ordersResponse = await request.get(`${appUrl}/api/orders`, { headers })
  expect(ordersResponse.ok()).toBeTruthy()
  const orders = await ordersResponse.json() as Array<{ id: string; order_number: string; patient_name: string }>
  const order = orders.find(item => item.patient_name === patientName)
  expect(order).toBeDefined()

  await page.goto('/reports')
  await page.getByRole('combobox', { name: 'Test order' }).click()
  await page.getByRole('option', { name: new RegExp(order!.order_number) }).click()
  await page.screenshot({
    path: resolve(screenshotDirectory, 'report-authorization-1366x768.png'),
    fullPage: false,
  })
  await page.getByRole('button', { name: 'Record authorization' }).click()
  await expect(page.getByText('Report authorization recorded.')).toBeVisible()
  await page.getByRole('button', { name: 'Generate and preview PDF' }).click()
  await expect(page.getByText('Authorized PDF report generated.')).toBeVisible()

  const pdfResponse = await request.post(
    `${appUrl}/api/reports/${order!.id}/generate`,
    { headers },
  )
  expect(pdfResponse.ok()).toBeTruthy()
  expect(pdfResponse.headers()['content-type']).toContain('application/pdf')
  const pdf = await pdfResponse.body()
  expect(pdf.subarray(0, 5).toString()).toBe('%PDF-')
  expect(pdf.byteLength).toBeGreaterThan(1_000)
  await writeFile(resolve(reportDirectory, 'fictional-qa-laboratory-report.pdf'), pdf)

  await page.goto('/report-designer')
  await page.getByRole('combobox', { name: 'Existing templates' }).click()
  await page.getByRole('option', { name: 'Fictional QA report - classic' }).click()
  await page.getByLabel('Font family').click()
  await page.getByRole('option', { name: 'Courier' }).click()
  await page.getByLabel('Font size').fill('11')
  await page.getByLabel('Accent colour').fill('#A45317')
  await page.getByLabel('Table header').fill('#78350F')
  await page.getByLabel('Report header text').fill('DEMO ONLY - CLASSIC TEMPLATE')
  await page.getByLabel('Report footer text').fill('Second fictional template')
  await page.getByLabel('Signature alignment').click()
  await page.getByRole('option', { name: 'Left' }).click()
  await page.getByRole('checkbox', { name: 'Default template' }).check()
  await page.getByRole('button', { name: 'Save template version' }).click()
  await expect(page.getByText('Report template saved to PostgreSQL.')).toBeVisible()

  await page.goto('/orders')
  await page.getByRole('button', { name: 'New test order' }).click()
  await page.getByRole('combobox', { name: 'Patient' }).click()
  await page.getByRole('option', { name: new RegExp(patientName) }).click()
  await page.locator('.selection-card').filter({ hasText: testName }).click()
  await page.getByLabel('Clinical notes').fill('Second fictional template verification.')
  await page.getByRole('button', { name: 'Create order and invoice' }).click()
  await expect(page.getByRole('dialog')).toBeHidden()
  const secondOrdersResponse = await request.get(`${appUrl}/api/orders`, { headers })
  expect(secondOrdersResponse.ok()).toBeTruthy()
  const updatedOrders = await secondOrdersResponse.json() as typeof orders
  const secondOrder = updatedOrders.find(item =>
    item.patient_name === patientName && item.id !== order!.id,
  )
  expect(secondOrder).toBeDefined()
  const secondOrderRow = page.getByRole('row').filter({ hasText: secondOrder!.order_number })
  await expect(secondOrderRow).toBeVisible()
  await Promise.all([
    page.waitForResponse(res => res.url().includes('/samples') && res.request().method() === 'POST' && res.ok()),
    secondOrderRow.getByRole('button', { name: 'Generate sample' }).click(),
  ])

  await page.goto('/samples')
  const secondBarcode = `BAR-${secondOrder!.id.slice(0, 8).toUpperCase()}`
  const secondSampleRow = page.getByRole('row').filter({ hasText: secondBarcode })
  await expect(secondSampleRow.getByRole('button', { name: 'Mark collected' })).toBeVisible()
  await secondSampleRow.getByRole('button', { name: 'Mark collected' }).click()
  await secondSampleRow.getByRole('button', { name: 'Receive in lab' }).click()
  await expect(secondSampleRow.getByText('RECEIVED')).toBeVisible()

  await page.goto('/results')
  await page.getByRole('combobox', { name: 'Patient / order / test' }).click()
  await page.getByRole('option', {
    name: new RegExp(`${patientName}.*${secondOrder!.order_number}.*${testName}`),
  }).click()
  await page.getByLabel('Numeric').nth(0).fill('7.3')
  await page.getByLabel('Numeric').nth(1).fill('18.1')
  await page.getByLabel('Professional comment').fill('Second fictional values for software verification only.')
  await page.getByRole('button', { name: 'Save draft' }).click()
  await page.getByRole('button', { name: 'Submit for review' }).click()
  await page.getByRole('button', { name: 'Approve result' }).click()
  await page.getByRole('button', { name: 'Authorize result' }).click()
  await expect(page.getByRole('button', { name: 'Authorize result' })).toHaveCount(0)

  await page.goto('/reports')
  await page.getByRole('combobox', { name: 'Test order' }).click()
  await page.getByRole('option', { name: new RegExp(secondOrder!.order_number) }).click()
  await page.getByRole('button', { name: 'Record authorization' }).click()
  await expect(page.getByText('Report authorization recorded.')).toBeVisible()
  await page.getByRole('button', { name: 'Generate and preview PDF' }).click()
  await expect(page.getByText('Authorized PDF report generated.')).toBeVisible()
  const secondPdfResponse = await request.post(
    `${appUrl}/api/reports/${secondOrder!.id}/generate`,
    { headers },
  )
  expect(secondPdfResponse.ok()).toBeTruthy()
  const secondPdf = await secondPdfResponse.body()
  expect(secondPdf.subarray(0, 5).toString()).toBe('%PDF-')
  expect(secondPdf.equals(pdf)).toBeFalsy()
  await writeFile(
    resolve(reportDirectory, 'fictional-qa-laboratory-report-classic.pdf'),
    secondPdf,
  )

  const worklistResponse = await request.get(`${appUrl}/api/results/worklist`, { headers })
  expect(worklistResponse.ok()).toBeTruthy()
  const worklist = await worklistResponse.json() as Array<{ patient_name: string; result_status: string }>
  expect(worklist.find(item => item.patient_name === patientName)?.result_status).toBe('AUTHORIZED')
})
