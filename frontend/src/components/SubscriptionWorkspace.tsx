import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  MenuItem,
  Skeleton,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material'
import { CheckCircle2, CreditCard, KeyRound, ShieldCheck } from 'lucide-react'
import { api } from '../api'

interface PlanItem {
  id: string
  name: string
  code: string
  monthly_price: number
  annual_price: number
  price_paise: number
  duration_months?: number | null
  description?: string | null
  sort_order?: number
}

interface CurrentSub {
  id: string
  plan_id: string
  plan_code: string
  plan_name: string
  status: string
  billing_cycle: string
  starts_at?: string | null
  activated_at?: string | null
  ends_at?: string | null
  price_paise?: number | null
  is_lifetime?: boolean
  is_expired?: boolean
}

interface SubTx {
  id: string
  amount: number
  amount_paise?: number | null
  currency: string
  status: string
  provider?: string | null
  provider_order_id?: string | null
  provider_reference?: string | null
  idempotency_key?: string | null
  verified_at?: string | null
  created_at: string
}

interface LicenseItem {
  id: string
  plan_code: string
  license_key: string
  installation_id: string
  issued_at: string
  expires_at?: string | null
  status: string
}

interface OverviewPayload {
  current: CurrentSub | null
  plans: PlanItem[]
  transactions: SubTx[]
  licenses: LicenseItem[]
  canManage: boolean
  paymentGatewayMode: string
  readOnlyClinicalAccessGuaranteed: boolean
}

interface CheckoutPayload {
  transactionId: string
  providerOrderId: string
  planCode: string
  planName: string
  amountPaise: number
  amountInr: number
  currency: string
  status: string
  mode: string
  testSignature: string
}

interface LicenseVerifyResult {
  valid: boolean
  expired?: boolean
  planCode?: string
  expiresAt?: string | null
  reason?: string
  readOnlyClinicalRecordsPreserved?: boolean
}

function formatInrFromPaise(paise?: number | null): string {
  const rupees = Math.round((Number(paise || 0)) / 100)
  return `INR ${rupees.toLocaleString('en-IN')}`
}

function formatDate(value?: string | null): string {
  if (!value) return '-'
  const d = new Date(value)
  return Number.isNaN(d.getTime()) ? String(value) : d.toLocaleDateString('en-IN', { dateStyle: 'medium' })
}

function getErr(reason: unknown, fallback: string): string {
  return (reason as { response?: { data?: { message?: string } } })?.response?.data?.message || fallback
}

export function SubscriptionWorkspace() {
  const queryClient = useQueryClient()

  const [selectedPlan, setSelectedPlan] = useState<PlanItem | null>(null)
  const [checkoutData, setCheckoutData] = useState<CheckoutPayload | null>(null)
  const [idempotencyKey, setIdempotencyKey] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const [licensePlanCode, setLicensePlanCode] = useState('YEARLY')
  const [installationId, setInstallationId] = useState('LAB-LOCAL-001')
  const [verifyKey, setVerifyKey] = useState('')
  const [verifyInstallId, setVerifyInstallId] = useState('LAB-LOCAL-001')
  const [verifyResult, setVerifyResult] = useState<LicenseVerifyResult | null>(null)

  const overviewQuery = useQuery({
    queryKey: ['subscription-overview'],
    queryFn: async () => {
      const { data } = await api.get('/subscriptions/overview')
      return data as OverviewPayload
    },
  })

  const checkoutMutation = useMutation({
    mutationFn: async (plan: PlanItem) => {
      const { data } = await api.post('/subscriptions/checkout', {
        planCode: plan.code,
        planId: plan.id,
      })
      return data as CheckoutPayload
    },
    onSuccess: data => {
      setCheckoutData(data)
      setIdempotencyKey(`CB-${data.providerOrderId}`)
      setError('')
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to start subscription checkout'))
    },
  })

  const verifyPaymentMutation = useMutation({
    mutationFn: async (paymentStatus: 'COMPLETED' | 'FAILED' | 'CANCELLED') => {
      if (!checkoutData) throw new Error('No checkout session active')
      const { data } = await api.post('/subscriptions/verify', {
        providerOrderId: checkoutData.providerOrderId,
        planCode: checkoutData.planCode,
        amountPaise: checkoutData.amountPaise,
        currency: checkoutData.currency,
        paymentStatus,
        signature: checkoutData.testSignature,
        idempotencyKey: idempotencyKey || `CB-${checkoutData.providerOrderId}`,
        providerReference: `STUB-REF-${checkoutData.providerOrderId}`,
      })
      return data as { deduplicated?: boolean; activated?: boolean; status: string; planCode?: string }
    },
    onSuccess: data => {
      setError('')
      if (data.deduplicated) {
        setNotice(`Duplicate callback safely ignored (transaction already ${data.status}).`)
      } else if (data.activated) {
        setNotice(`Subscription verified and activated on ${data.planCode} plan.`)
        setSelectedPlan(null)
        setCheckoutData(null)
      } else {
        setNotice(`Payment recorded as ${data.status}. Subscription was not activated.`)
        setSelectedPlan(null)
        setCheckoutData(null)
      }
      queryClient.invalidateQueries({ queryKey: ['subscription-overview'] })
      queryClient.invalidateQueries({ queryKey: ['subscriptions'] })
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Payment verification failed'))
    },
  })

  const issueLicenseMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post('/subscriptions/licenses/issue', {
        planCode: licensePlanCode,
        installationId: installationId.trim(),
      })
      return data as { licenseKey: string; planCode: string; expiresAt?: string | null }
    },
    onSuccess: data => {
      setError('')
      setVerifyKey(data.licenseKey)
      setVerifyInstallId(installationId.trim())
      setNotice(`Signed offline license issued: ${data.licenseKey}`)
      queryClient.invalidateQueries({ queryKey: ['subscription-overview'] })
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to issue offline license'))
    },
  })

  const verifyLicenseMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post('/subscriptions/licenses/verify', {
        licenseKey: verifyKey.trim(),
        installationId: verifyInstallId.trim(),
      })
      return data as LicenseVerifyResult
    },
    onSuccess: data => {
      setVerifyResult(data)
      setError('')
    },
    onError: reason => {
      setVerifyResult(null)
      setError(getErr(reason, 'Unable to verify offline license'))
    },
  })

  const overview = overviewQuery.data
  const current = overview?.current
  const plans = overview?.plans || []
  const transactions = overview?.transactions || []
  const licenses = overview?.licenses || []
  const canManage = overview?.canManage ?? true

  const orderedPlans = plans.filter(p => ['YEARLY', 'THREE_YEAR', 'LIFETIME'].includes(p.code))
  const displayPlans = orderedPlans.length > 0 ? orderedPlans : plans

  return (
    <Box>
      <Box sx={{ mb: 2.5 }}>
        <Typography variant="h5" fontWeight={700}>Subscription</Typography>
        <Typography variant="body2" color="text.secondary">
          Laboratory subscription plans, verified activation, invoice history, and offline licensing
        </Typography>
      </Box>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {notice && <Alert severity="success" sx={{ mb: 2 }}>{notice}</Alert>}

      <Alert severity="info" sx={{ mb: 2.5 }}>
        Payment gateway is running in <strong>stub / pending credentials</strong> mode. Live billing requires verified provider keys and business approval on taxes, renewal terms, device limits, and lifetime support policy. Existing clinical records and exports remain accessible even if a plan expires.
      </Alert>

      {overviewQuery.isLoading ? (
        <Skeleton variant="rounded" height={220} sx={{ mb: 2.5 }} />
      ) : (
        <>
          {/* Current Subscription Card */}
          <Card variant="outlined" className="panel-card" sx={{ mb: 3, borderRadius: 3 }}>
            <CardContent sx={{ p: 2.5 }}>
              <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} gap={1.5}>
                <Box>
                  <Typography variant="overline" color="text.secondary" fontWeight={700}>
                    Current entitlement
                  </Typography>
                  {current ? (
                    <Stack spacing={0.5} mt={0.5}>
                      <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                        <Typography variant="h6" fontWeight={800}>{current.plan_name}</Typography>
                        <Chip
                          size="small"
                          label={current.is_expired ? 'EXPIRED' : current.status}
                          color={current.is_expired ? 'error' : current.status === 'ACTIVE' ? 'success' : 'warning'}
                        />
                        {current.is_lifetime && <Chip size="small" variant="outlined" color="primary" label="Lifetime" />}
                      </Stack>
                      <Typography variant="body2" color="text.secondary">
                        Activated: <strong>{formatDate(current.activated_at || current.starts_at)}</strong>
                        {' · '}
                        Expiry: <strong>{current.is_lifetime || !current.ends_at ? 'No fixed expiry (Lifetime)' : formatDate(current.ends_at)}</strong>
                      </Typography>
                    </Stack>
                  ) : (
                    <Typography variant="body2" color="text.secondary" mt={0.5}>
                      No active subscription configured yet. Select one of the plans below to review checkout details.
                    </Typography>
                  )}
                </Box>
                <Chip
                  icon={<ShieldCheck size={16} />}
                  label="Clinical records preserved on expiry"
                  variant="outlined"
                  color="success"
                />
              </Stack>
            </CardContent>
          </Card>

          {/* 3-Tier Plan Cards */}
          <Box
            sx={{
              display: 'grid',
              gridTemplateColumns: { xs: '1fr', md: 'repeat(3, 1fr)' },
              gap: 2.5,
              mb: 3,
            }}
          >
            {displayPlans.map(plan => {
              const isCurrent = current?.plan_code === plan.code && current?.status === 'ACTIVE' && !current?.is_expired
              const durationText =
                plan.description ||
                (plan.code === 'LIFETIME'
                  ? 'No fixed expiry'
                  : plan.duration_months
                    ? `${plan.duration_months} months`
                    : '12 months')

              return (
                <Card
                  key={plan.id}
                  variant="outlined"
                  sx={{
                    borderRadius: 3,
                    bgcolor: '#f1f7f8',
                    borderColor: isCurrent ? '#0f766e' : '#d5e4e6',
                    borderWidth: isCurrent ? 2 : 1,
                    display: 'flex',
                    flexDirection: 'column',
                    justifyContent: 'space-between',
                  }}
                >
                  <CardContent sx={{ p: 3 }}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
                      <Typography variant="subtitle2" fontWeight={800} sx={{ color: '#0f766e', letterSpacing: 0.6 }}>
                        {plan.name.toUpperCase()}
                      </Typography>
                      {isCurrent && <Chip size="small" color="success" label="Current" />}
                    </Stack>
                    <Typography variant="h4" fontWeight={850} sx={{ color: '#0f2942', mb: 1 }}>
                      {formatInrFromPaise(plan.price_paise)}
                    </Typography>
                    <Typography variant="body2" color="text.secondary" mb={2.5}>
                      {durationText}
                    </Typography>
                    <Button
                      variant={isCurrent ? 'outlined' : 'text'}
                      disabled={!canManage}
                      onClick={() => {
                        setSelectedPlan(plan)
                        setCheckoutData(null)
                        setError('')
                        setNotice('')
                      }}
                      sx={{
                        px: isCurrent ? 2 : 0,
                        fontWeight: 700,
                        color: '#0f766e',
                        justifyContent: 'flex-start',
                      }}
                    >
                      {isCurrent ? 'Renew / Manage plan' : 'Select plan'}
                    </Button>
                  </CardContent>
                </Card>
              )
            })}
          </Box>

          <Typography variant="caption" color="text.secondary" display="block" sx={{ mb: 3 }}>
            Pricing is stored authoritatively in paise (YEARLY: 299900, THREE_YEAR: 499900, LIFETIME: 999900). Applicable taxes, renewal/upgrade proration, device limits, and lifetime support terms require owner confirmation prior to production billing.
          </Typography>

          {/* Offline Licensing Section */}
          <Card variant="outlined" className="panel-card" sx={{ mb: 3, borderRadius: 3 }}>
            <CardContent sx={{ p: 2.5 }}>
              <Stack direction="row" spacing={1} alignItems="center" mb={1.5}>
                <KeyRound size={18} />
                <Typography fontWeight={800}>Offline license entitlements (Local deployment)</Typography>
              </Stack>
              <Typography variant="body2" color="text.secondary" mb={2}>
                Generate and verify HMAC-signed license entitlements bound to a local installation ID for offline laboratory deployments.
              </Typography>

              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' },
                  gap: 2.5,
                }}
              >
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={700}>Issue signed license</Typography>
                  <TextField
                    select
                    size="small"
                    label="Entitlement plan"
                    value={licensePlanCode}
                    onChange={e => setLicensePlanCode(e.target.value)}
                  >
                    <MenuItem value="YEARLY">Yearly (12 months)</MenuItem>
                    <MenuItem value="THREE_YEAR">Three Years (36 months)</MenuItem>
                    <MenuItem value="LIFETIME">Lifetime (No fixed expiry)</MenuItem>
                  </TextField>
                  <TextField
                    size="small"
                    label="Installation ID"
                    value={installationId}
                    onChange={e => setInstallationId(e.target.value)}
                  />
                  <Button
                    variant="outlined"
                    disabled={!canManage || !installationId.trim() || issueLicenseMutation.isPending}
                    onClick={() => issueLicenseMutation.mutate()}
                    sx={{ alignSelf: 'flex-start' }}
                  >
                    Issue offline license
                  </Button>
                </Stack>

                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={700}>Verify signed license</Typography>
                  <TextField
                    size="small"
                    label="License key"
                    value={verifyKey}
                    onChange={e => setVerifyKey(e.target.value)}
                    placeholder="VLC-YEARLY-..."
                  />
                  <TextField
                    size="small"
                    label="Target installation ID"
                    value={verifyInstallId}
                    onChange={e => setVerifyInstallId(e.target.value)}
                  />
                  <Button
                    variant="contained"
                    disabled={!verifyKey.trim() || !verifyInstallId.trim() || verifyLicenseMutation.isPending}
                    onClick={() => verifyLicenseMutation.mutate()}
                    sx={{ alignSelf: 'flex-start' }}
                  >
                    Verify license
                  </Button>
                  {verifyResult && (
                    <Alert severity={verifyResult.valid ? 'success' : 'warning'}>
                      {verifyResult.valid
                        ? `Valid ${verifyResult.planCode} license${verifyResult.expiresAt ? ` (expires ${formatDate(verifyResult.expiresAt)})` : ' (Lifetime)'}.`
                        : verifyResult.reason || 'License verification failed.'}
                    </Alert>
                  )}
                </Stack>
              </Box>

              {licenses.length > 0 && (
                <Box sx={{ mt: 2.5, overflowX: 'auto' }}>
                  <Table size="small" className="enterprise-table">
                    <TableHead>
                      <TableRow>
                        <TableCell>License key</TableCell>
                        <TableCell>Plan</TableCell>
                        <TableCell>Installation ID</TableCell>
                        <TableCell>Expiry</TableCell>
                        <TableCell>Status</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {licenses.map(lic => (
                        <TableRow key={lic.id}>
                          <TableCell><Typography variant="body2" fontWeight={700}>{lic.license_key}</Typography></TableCell>
                          <TableCell>{lic.plan_code}</TableCell>
                          <TableCell>{lic.installation_id}</TableCell>
                          <TableCell>{lic.expires_at ? formatDate(lic.expires_at) : 'Lifetime'}</TableCell>
                          <TableCell><Chip size="small" label={lic.status} color={lic.status === 'ACTIVE' ? 'success' : 'default'} /></TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </Box>
              )}
            </CardContent>
          </Card>

          {/* Transaction / Invoice History */}
          <Card variant="outlined" className="panel-card" sx={{ borderRadius: 3 }}>
            <CardContent sx={{ p: 2.5 }}>
              <Stack direction="row" spacing={1} alignItems="center" mb={1.5}>
                <CreditCard size={18} />
                <Typography fontWeight={800}>Payment & invoice transactions</Typography>
              </Stack>
              {transactions.length === 0 ? (
                <Typography variant="body2" color="text.secondary">
                  No subscription transactions recorded yet.
                </Typography>
              ) : (
                <Box sx={{ overflowX: 'auto' }}>
                  <Table size="small" className="enterprise-table">
                    <TableHead>
                      <TableRow>
                        <TableCell>Order ID</TableCell>
                        <TableCell>Amount</TableCell>
                        <TableCell>Status</TableCell>
                        <TableCell>Provider</TableCell>
                        <TableCell>Date</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {transactions.map(tx => (
                        <TableRow key={tx.id}>
                          <TableCell>{tx.provider_order_id || tx.provider_reference || tx.id.slice(0, 8)}</TableCell>
                          <TableCell><strong>{formatInrFromPaise(tx.amount_paise ?? Math.round(Number(tx.amount || 0) * 100))}</strong></TableCell>
                          <TableCell>
                            <Chip
                              size="small"
                              label={tx.status}
                              color={tx.status === 'COMPLETED' ? 'success' : tx.status === 'PENDING' ? 'warning' : 'error'}
                            />
                          </TableCell>
                          <TableCell>{tx.provider || '-'}</TableCell>
                          <TableCell>{formatDate(tx.verified_at || tx.created_at)}</TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </Box>
              )}
            </CardContent>
          </Card>
        </>
      )}

      {/* Confirmation & Server-Side Verification Dialog */}
      <Dialog
        open={!!selectedPlan}
        onClose={() => {
          setSelectedPlan(null)
          setCheckoutData(null)
        }}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>Confirm subscription plan</DialogTitle>
        <DialogContent dividers>
          {selectedPlan && (
            <Stack spacing={2}>
              <Stack direction="row" justifyContent="space-between" alignItems="center">
                <Box>
                  <Typography variant="subtitle1" fontWeight={800}>{selectedPlan.name}</Typography>
                  <Typography variant="body2" color="text.secondary">
                    Code: {selectedPlan.code} · {selectedPlan.description || 'Standard duration'}
                  </Typography>
                </Box>
                <Typography variant="h6" fontWeight={800} sx={{ color: '#0f766e' }}>
                  {formatInrFromPaise(selectedPlan.price_paise)}
                </Typography>
              </Stack>

              <Divider />

              {!checkoutData ? (
                <Alert severity="info">
                  Confirm the selected plan and payable amount ({formatInrFromPaise(selectedPlan.price_paise)}). Clicking <strong>Create checkout order</strong> generates a server-side order in stub mode—activation only happens after server signature verification.
                </Alert>
              ) : (
                <Stack spacing={1.5}>
                  <Alert severity="success" icon={<CheckCircle2 size={18} />}>
                    Checkout order <strong>{checkoutData.providerOrderId}</strong> created (amount: {checkoutData.amountPaise} paise / {checkoutData.currency}).
                  </Alert>
                  <Typography variant="body2" color="text.secondary">
                    Live payment gateway credentials are not configured. Use the controls below to test server-side signature verification, idempotency deduplication, or failed/cancelled callbacks:
                  </Typography>
                  <TextField
                    size="small"
                    label="Callback idempotency key"
                    value={idempotencyKey}
                    onChange={e => setIdempotencyKey(e.target.value)}
                  />
                </Stack>
              )}
            </Stack>
          )}
        </DialogContent>
        <DialogActions sx={{ px: 3, py: 2, flexWrap: 'wrap', gap: 1 }}>
          <Button
            onClick={() => {
              setSelectedPlan(null)
              setCheckoutData(null)
            }}
          >
            Cancel
          </Button>
          {selectedPlan && !checkoutData && (
            <Button
              variant="contained"
              disabled={checkoutMutation.isPending}
              onClick={() => checkoutMutation.mutate(selectedPlan)}
            >
              Create checkout order
            </Button>
          )}
          {checkoutData && (
            <>
              <Button
                variant="outlined"
                color="error"
                disabled={verifyPaymentMutation.isPending}
                onClick={() => verifyPaymentMutation.mutate('FAILED')}
              >
                Simulate failed
              </Button>
              <Button
                variant="outlined"
                disabled={verifyPaymentMutation.isPending}
                onClick={() => verifyPaymentMutation.mutate('CANCELLED')}
              >
                Simulate cancelled
              </Button>
              <Button
                variant="contained"
                color="success"
                disabled={verifyPaymentMutation.isPending}
                onClick={() => verifyPaymentMutation.mutate('COMPLETED')}
              >
                Verify signature & activate
              </Button>
            </>
          )}
        </DialogActions>
      </Dialog>
    </Box>
  )
}