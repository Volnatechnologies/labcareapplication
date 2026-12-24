import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Collapse,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  IconButton,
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
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Edit3,
  Eye,
  History,
  RefreshCw,
  ShieldCheck,
} from 'lucide-react'
import { api } from '../api'

interface PendingOrderRow {
  order_id: string
  order_number: string
  order_status: string
  result_revision: number
  patient_id: string
  patient_name: string
  patient_number: string
  sample_id?: string | null
  accession_number?: string | null
  specimen_type?: string | null
  sample_status?: string | null
  report_id?: string | null
  report_status?: string | null
  total_panels?: number
  authorized_panels?: number
  submitted_panels?: number
  investigation_names?: string | null
}

interface EntryParameter {
  parameterId: string
  code?: string | null
  name: string
  parameterType?: string | null
  unit?: string | null
  decimalPlaces?: number | null
  sortOrder?: number | null
  required?: boolean | null
  allowedOptions?: string[] | null
  lowValue?: number | string | null
  highValue?: number | string | null
  textualRange?: string | null
  referenceDisplay?: string | null
  value?: string | null
  flag?: string | null
  remark?: string | null
}

interface EntryPanel {
  orderItemId: string
  testId: string
  testCode?: string | null
  testName: string
  specimenType?: string | null
  resultId?: string | null
  resultStatus: string
  version: number
  comment: string
  amendedAt?: string | null
  amendmentReason?: string | null
  parameters: EntryParameter[]
}

interface RevisionItem {
  id: string
  revision_number: number
  action: string
  reason?: string | null
  created_at: string
  actor_name?: string | null
}

interface EntryOrder {
  order_id: string
  order_number: string
  order_status: string
  result_revision: number
  patient_name: string
  patient_number: string
  sex?: string | null
  date_of_birth?: string | null
  doctor_name?: string | null
  sample_id?: string | null
  accession_number?: string | null
  specimen_type?: string | null
  sample_status?: string | null
  report_id?: string | null
  report_status?: string | null
  amended_at?: string | null
  amendment_reason?: string | null
}

interface EntryPayload {
  order: EntryOrder
  revision: number
  panels: EntryPanel[]
  revisions: RevisionItem[]
}

interface ParamEdit {
  value?: string
  flag?: string
  remark?: string
}

type ParamEditMap = Record<string, ParamEdit>
type StringMap = Record<string, string>
type BoolMap = Record<string, boolean>

function computeClientFlag(raw: string, low: unknown, high: unknown, paramType: string): string {
  const trimmed = raw.trim()
  if (!trimmed) return 'PENDING'
  if (paramType !== 'NUMERIC' && paramType !== 'CALCULATED') return 'NORMAL'
  const num = Number(trimmed)
  if (Number.isNaN(num)) return 'PENDING'
  const hasLow = low !== null && low !== undefined && low !== ''
  const hasHigh = high !== null && high !== undefined && high !== ''
  if (hasLow && num < Number(low)) return 'LOW'
  if (hasHigh && num > Number(high)) return 'HIGH'
  if (hasLow || hasHigh) return 'NORMAL'
  return 'NORMAL'
}

function formatStatusLabel(status?: string | null): string {
  if (!status) return 'Pending'
  return status
    .toLowerCase()
    .split('_')
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ')
}

function countDecimals(raw: string): number {
  const normalized = raw.trim()
  const dotIndex = normalized.indexOf('.')
  if (dotIndex === -1) return 0
  return normalized.slice(dotIndex + 1).replace(/0+$/, '').length
}

function extractApiError(reason: unknown, fallback: string) {
  const response = (reason as {
    response?: {
      status?: number
      data?: { message?: string; fields?: StringMap; currentRevision?: number }
    }
  })?.response
  return {
    status: response?.status ?? 0,
    message: response?.data?.message || fallback,
    fields: response?.data?.fields || {},
    currentRevision: response?.data?.currentRevision,
  }
}

export function ResultEntryWorkspace() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [orderId, setOrderId] = useState('')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [paramEdits, setParamEdits] = useState<ParamEditMap>({})
  const [commentEdits, setCommentEdits] = useState<StringMap>({})
  const [collapsedPanels, setCollapsedPanels] = useState<BoolMap>({})
  const [fieldErrors, setFieldErrors] = useState<StringMap>({})
  const [dirty, setDirty] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [conflictRevision, setConflictRevision] = useState<number | null>(null)
  const [previewOpen, setPreviewOpen] = useState(false)
  const [revisionsOpen, setRevisionsOpen] = useState(false)
  const [amendOpen, setAmendOpen] = useState(false)
  const [amendReason, setAmendReason] = useState('')

  const revisionRef = useRef<number>(1)
  const inputRefs = useRef<Array<HTMLInputElement | null>>([])

  const pendingQuery = useQuery({
    queryKey: ['pending-orders', statusFilter],
    queryFn: async () => {
      const { data } = await api.get('/reports/pending', { params: { status: statusFilter } })
      return (data || []) as PendingOrderRow[]
    },
  })

  const entryQuery = useQuery({
    queryKey: ['result-entry', orderId],
    enabled: !!orderId,
    queryFn: async () => {
      const { data } = await api.get(`/reports/${orderId}/entry`)
      return data as EntryPayload
    },
  })

  useEffect(() => {
    if (entryQuery.data?.revision !== undefined) {
      revisionRef.current = entryQuery.data.revision
    }
  }, [entryQuery.data?.revision])

  useEffect(() => {
    const onBeforeUnload = (event: BeforeUnloadEvent) => {
      if (!dirty) return
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', onBeforeUnload)
    return () => window.removeEventListener('beforeunload', onBeforeUnload)
  }, [dirty])

  const pendingRows = pendingQuery.data || []

  const filteredOrders = useMemo(() => {
    const q = search.trim().toLowerCase()
    return pendingRows.filter(row => {
      if (row.order_id === orderId) return true
      if (!q) return true
      return (
        String(row.patient_name || '').toLowerCase().includes(q) ||
        String(row.patient_number || '').toLowerCase().includes(q) ||
        String(row.order_number || '').toLowerCase().includes(q) ||
        String(row.accession_number || '').toLowerCase().includes(q) ||
        String(row.investigation_names || '').toLowerCase().includes(q)
      )
    })
  }, [pendingRows, search, orderId])

  const entry = entryQuery.data
  const panels = entry?.panels || []
  const order = entry?.order

  const allAuthorized = panels.length > 0 && panels.every(p => p.resultStatus === 'AUTHORIZED')
  const anySubmitted = panels.some(p => p.resultStatus === 'SUBMITTED')
  const anyApproved = panels.some(p => p.resultStatus === 'APPROVED')
  const sampleReady = order?.sample_status === 'RECEIVED'
  const investigationSummary = panels.map(p => p.testName).join(', ') || 'No investigations'

  const getParamState = (param: EntryParameter) => {
    const edit = paramEdits[param.parameterId]
    const value = edit?.value !== undefined ? edit.value : (param.value ?? '')
    const flag = edit?.flag !== undefined ? edit.flag : (param.flag ?? 'PENDING')
    const remark = edit?.remark !== undefined ? edit.remark : (param.remark ?? '')
    return { value, flag, remark }
  }

  const getPanelComment = (panel: EntryPanel) =>
    commentEdits[panel.orderItemId] !== undefined ? commentEdits[panel.orderItemId] : (panel.comment ?? '')

  const buildPanelsPayload = () =>
    panels.map(panel => ({
      orderItemId: panel.orderItemId,
      comment: getPanelComment(panel),
      parameters: panel.parameters.map(param => {
        const state = getParamState(param)
        return {
          parameterId: param.parameterId,
          value: state.value,
          flag: state.flag || null,
          remark: state.remark.trim() || null,
        }
      }),
    }))

  const validateClientSide = (requireAllRequired: boolean): boolean => {
    const nextErrors: StringMap = {}
    for (const panel of panels) {
      for (const param of panel.parameters) {
        const type = (param.parameterType || 'NUMERIC').toUpperCase()
        const state = getParamState(param)
        const trimmed = state.value.trim()
        if (!trimmed) {
          if (requireAllRequired && param.required !== false) {
            nextErrors[param.parameterId] = 'Required parameter cannot be blank'
          }
          continue
        }
        if (type === 'NUMERIC' || type === 'CALCULATED') {
          if (!/^-?\d+(\.\d+)?$/.test(trimmed)) {
            nextErrors[param.parameterId] = 'Enter a valid numeric value'
            continue
          }
          if (param.decimalPlaces !== null && param.decimalPlaces !== undefined && countDecimals(trimmed) > param.decimalPlaces) {
            nextErrors[param.parameterId] = `Max ${param.decimalPlaces} decimal place(s) allowed (no automatic rounding)`
          }
        } else if (type === 'QUALITATIVE' && param.allowedOptions && param.allowedOptions.length > 0) {
          const ok = param.allowedOptions.some(opt => opt.toLowerCase() === trimmed.toLowerCase())
          if (!ok) {
            nextErrors[param.parameterId] = `Allowed: ${param.allowedOptions.join(', ')}`
          }
        }
      }
    }
    setFieldErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) {
      setError('Please fix the highlighted rows before continuing.')
      setNotice('')
      return false
    }
    setError('')
    return true
  }

  const handleApiError = (reason: unknown, fallback: string) => {
    const parsed = extractApiError(reason, fallback)
    setNotice('')
    setError(parsed.message)
    if (Object.keys(parsed.fields).length > 0) {
      setFieldErrors(parsed.fields)
    }
    if (parsed.status === 409) {
      setConflictRevision(parsed.currentRevision ?? revisionRef.current + 1)
    }
  }

  const saveDraftMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.put(`/reports/${orderId}/results`, {
        expectedRevision: revisionRef.current,
        sampleId: order?.sample_id || null,
        panels: buildPanelsPayload(),
      })
      return data as { revision: number; savedPanels: number; savedParameters: number }
    },
    onSuccess: data => {
      revisionRef.current = data.revision
      setDirty(false)
      setFieldErrors({})
      setConflictRevision(null)
      setError('')
      setNotice(`Draft saved (${data.savedPanels} panel(s), rev #${data.revision}).`)
      queryClient.invalidateQueries({ queryKey: ['result-entry', orderId] })
      queryClient.invalidateQueries({ queryKey: ['pending-orders'] })
      queryClient.invalidateQueries({ queryKey: ['result-worklist'] })
    },
    onError: reason => handleApiError(reason, 'Unable to save draft results'),
  })

  const submitMutation = useMutation({
    mutationFn: async () => {
      let currentRev = revisionRef.current
      if (dirty || panels.some(p => !p.resultId)) {
        const saved = (await api.put(`/reports/${orderId}/results`, {
          expectedRevision: currentRev,
          sampleId: order?.sample_id || null,
          panels: buildPanelsPayload(),
        })).data as { revision: number }
        currentRev = saved.revision
        revisionRef.current = currentRev
      }
      const { data } = await api.post(`/reports/${orderId}/submit`, {
        expectedRevision: currentRev,
      })
      return data as { revision: number }
    },
    onSuccess: data => {
      revisionRef.current = data.revision
      setDirty(false)
      setFieldErrors({})
      setConflictRevision(null)
      setError('')
      setNotice('Results submitted for clinical review.')
      queryClient.invalidateQueries({ queryKey: ['result-entry', orderId] })
      queryClient.invalidateQueries({ queryKey: ['pending-orders'] })
      queryClient.invalidateQueries({ queryKey: ['result-worklist'] })
    },
    onError: reason => handleApiError(reason, 'Unable to submit results for review'),
  })

  const reviewMutation = useMutation({
    mutationFn: async (reviewStatus: 'APPROVED' | 'CORRECTION_REQUESTED') => {
      const targets = panels.filter(p => p.resultStatus === 'SUBMITTED' && p.resultId)
      if (targets.length === 0) throw new Error('No submitted panels available to review')
      await Promise.all(
        targets.map(panel =>
          api.patch(`/results/${panel.resultId}/review`, {
            status: reviewStatus,
            comment: getPanelComment(panel),
          })
        )
      )
      return reviewStatus
    },
    onSuccess: reviewStatus => {
      setError('')
      setNotice(
        reviewStatus === 'APPROVED'
          ? 'Results approved and ready for authorization.'
          : 'Correction requested from technician.'
      )
      queryClient.invalidateQueries({ queryKey: ['result-entry', orderId] })
      queryClient.invalidateQueries({ queryKey: ['pending-orders'] })
      queryClient.invalidateQueries({ queryKey: ['result-worklist'] })
    },
    onError: reason => handleApiError(reason, 'Unable to review results. Verify your reviewer role.'),
  })

  const authorizeMutation = useMutation({
    mutationFn: async () => {
      const targets = panels.filter(p => p.resultStatus === 'APPROVED' && p.resultId)
      if (targets.length === 0) throw new Error('No approved panels available to authorize')
      await Promise.all(targets.map(panel => api.patch(`/results/${panel.resultId}/authorize`)))
    },
    onSuccess: () => {
      setError('')
      setNotice('Result authorized.')
      queryClient.invalidateQueries({ queryKey: ['result-entry', orderId] })
      queryClient.invalidateQueries({ queryKey: ['pending-orders'] })
      queryClient.invalidateQueries({ queryKey: ['result-worklist'] })
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
    },
    onError: reason => handleApiError(reason, 'Unable to authorize results.'),
  })

  const amendMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post(`/reports/${orderId}/amend`, {
        expectedRevision: revisionRef.current,
        reason: amendReason.trim(),
        panels: buildPanelsPayload(),
      })
      return data as { revision: number }
    },
    onSuccess: data => {
      revisionRef.current = data.revision
      setDirty(false)
      setAmendOpen(false)
      setAmendReason('')
      setFieldErrors({})
      setConflictRevision(null)
      setError('')
      setNotice(`Amended revision #${data.revision} recorded with audit trail.`)
      queryClient.invalidateQueries({ queryKey: ['result-entry', orderId] })
      queryClient.invalidateQueries({ queryKey: ['pending-orders'] })
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
    },
    onError: reason => handleApiError(reason, 'Unable to amend results.'),
  })

  const selectOrder = (nextOrderId: string) => {
    if (dirty && nextOrderId !== orderId) {
      const proceed = window.confirm('You have unsaved changes. Discard them and switch orders?')
      if (!proceed) return
    }
    setOrderId(nextOrderId)
    setParamEdits({})
    setCommentEdits({})
    setCollapsedPanels({})
    setFieldErrors({})
    setDirty(false)
    setConflictRevision(null)
    setError('')
    setNotice('')
  }

  const reloadLatest = () => {
    setParamEdits({})
    setCommentEdits({})
    setFieldErrors({})
    setDirty(false)
    setConflictRevision(null)
    setError('')
    entryQuery.refetch()
  }

  const updateParamValue = (param: EntryParameter, nextValue: string) => {
    const type = (param.parameterType || 'NUMERIC').toUpperCase()
    const autoFlag = computeClientFlag(nextValue, param.lowValue, param.highValue, type)
    setParamEdits(prev => ({
      ...prev,
      [param.parameterId]: {
        ...prev[param.parameterId],
        value: nextValue,
        flag: autoFlag,
      },
    }))
    setFieldErrors(prev => {
      if (!prev[param.parameterId]) return prev
      const copy = { ...prev }
      delete copy[param.parameterId]
      return copy
    })
    setDirty(true)
  }

  const updateParamField = (parameterId: string, key: 'flag' | 'remark', nextValue: string) => {
    setParamEdits(prev => ({
      ...prev,
      [parameterId]: {
        ...prev[parameterId],
        [key]: nextValue,
      },
    }))
    setDirty(true)
  }

  const handleEnterAdvance = (index: number, event: React.KeyboardEvent) => {
    if (event.key !== 'Enter') return
    event.preventDefault()
    const next = inputRefs.current[index + 1]
    if (next) {
      next.focus()
      next.select()
    }
  }

  const busy =
    saveDraftMutation.isPending ||
    submitMutation.isPending ||
    reviewMutation.isPending ||
    authorizeMutation.isPending ||
    amendMutation.isPending

  let flatInputIndex = 0
  inputRefs.current = []

  return (
    <Box>
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1} sx={{ mb: 2.5 }}>
        <Box>
          <Typography variant="h5" fontWeight={700}>Result entry</Typography>
          <Typography variant="body2" color="text.secondary">
            Enter multi-parameter panels in one editable grid with keyboard navigation, validation, and revision audit
          </Typography>
        </Box>
        {dirty && (
          <Chip
            icon={<AlertTriangle size={15} />}
            label="Unsaved changes"
            color="warning"
            size="small"
            sx={{ fontWeight: 600 }}
          />
        )}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {notice && <Alert severity="success" sx={{ mb: 2 }}>{notice}</Alert>}
      {conflictRevision !== null && (
        <Alert
          severity="warning"
          sx={{ mb: 2 }}
          action={
            <Button color="inherit" size="small" startIcon={<RefreshCw size={15} />} onClick={reloadLatest}>
              Reload latest
            </Button>
          }
        >
          Another session updated this order (latest revision #{conflictRevision}). Reload before saving to avoid overwriting changes.
        </Alert>
      )}

      <Card variant="outlined" className="panel-card" sx={{ mb: 2.5 }}>
        <CardContent>
          <Stack spacing={1.75}>
            <Stack direction={{ xs: 'column', md: 'row' }} gap={1.5}>
              <TextField
                size="small"
                label="Search patient, accession or order ID"
                value={search}
                onChange={e => setSearch(e.target.value)}
                sx={{ flex: 1 }}
              />
              <TextField
                select
                size="small"
                label="Filter status"
                value={statusFilter}
                onChange={e => setStatusFilter(e.target.value)}
                sx={{ minWidth: 190 }}
              >
                <MenuItem value="ALL">All orders</MenuItem>
                <MenuItem value="PENDING">Pending results</MenuItem>
                <MenuItem value="AUTHORIZED">Authorized reports</MenuItem>
              </TextField>
            </Stack>

            <TextField
              select
              size="small"
              label="Patient / order / test"
              value={orderId}
              onChange={e => selectOrder(e.target.value)}
            >
              {filteredOrders.map(row => (
                <MenuItem key={row.order_id} value={row.order_id}>
                  {row.patient_number} · {row.patient_name} · {row.order_number} · {row.investigation_names || 'Order'} ({row.report_status || 'PENDING'})
                </MenuItem>
              ))}
            </TextField>
          </Stack>
        </CardContent>
      </Card>

      {entryQuery.isLoading && orderId && <Skeleton variant="rounded" height={240} sx={{ mb: 2 }} />}

      {order && (
        <Stack spacing={2.5}>
          {/* Patient & Investigation Summary Card (matching CBC mockup) */}
          <Card variant="outlined" sx={{ borderRadius: 3, boxShadow: '0 2px 10px rgba(15, 23, 42, 0.04)' }}>
            <CardContent sx={{ p: 2.5 }}>
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' },
                  gap: 2,
                }}
              >
                <Box>
                  <Typography variant="caption" color="text.secondary">Patient</Typography>
                  <Typography variant="subtitle1" fontWeight={700}>{order.patient_name}</Typography>
                </Box>
                <Box>
                  <Typography variant="caption" color="text.secondary">Investigation</Typography>
                  <Typography variant="subtitle1" fontWeight={700}>{investigationSummary}</Typography>
                </Box>
                <Box>
                  <Typography variant="caption" color="text.secondary">Patient ID</Typography>
                  <Typography variant="body1" fontWeight={500}>
                    {order.patient_number}
                    {order.sex ? ` · ${order.sex}` : ''}
                  </Typography>
                </Box>
                <Box>
                  <Typography variant="caption" color="text.secondary">Sample status</Typography>
                  <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                    <Typography
                      variant="body1"
                      fontWeight={600}
                      sx={{ color: sampleReady ? '#0f766e' : '#b45309' }}
                    >
                      {formatStatusLabel(order.sample_status)}
                    </Typography>
                    {order.accession_number && (
                      <Typography variant="caption" color="text.secondary">
                        ({order.accession_number}{order.specimen_type ? ` · ${order.specimen_type}` : ''})
                      </Typography>
                    )}
                    <Chip size="small" variant="outlined" label={`Rev #${entry?.revision ?? 1}`} />
                  </Stack>
                </Box>
              </Box>
            </CardContent>
          </Card>

          {!sampleReady && (
            <Alert severity="warning">
              Sample status is <strong>{order.sample_status || 'NOT CREATED'}</strong>. You can save an incomplete draft now, and submit for review once the sample is marked <strong>RECEIVED</strong>.
            </Alert>
          )}

          {allAuthorized && (
            <Alert
              severity="success"
              action={
                <Button
                  size="small"
                  color="inherit"
                  startIcon={<Edit3 size={15} />}
                  onClick={() => setAmendOpen(true)}
                >
                  Amend report
                </Button>
              }
            >
              All panels in this order are authorized and locked.
              {order.amendment_reason ? ` Last amendment: ${order.amendment_reason}` : ' Proceed to Laboratory reports to generate or print the report.'}
            </Alert>
          )}

          {/* Editable Multi-Parameter Grid per Panel */}
          {panels.map((panel, panelIdx) => {
            const isCollapsed = !!collapsedPanels[panel.orderItemId]
            const panelLocked = panel.resultStatus === 'AUTHORIZED'
            const panelComment = getPanelComment(panel)

            return (
              <Card key={panel.orderItemId} variant="outlined" sx={{ borderRadius: 3, overflow: 'hidden' }}>
                <Stack
                  direction="row"
                  justifyContent="space-between"
                  alignItems="center"
                  sx={{ px: 2.5, py: 1.5, bgcolor: '#f8fafc', borderBottom: '1px solid #e2e8f0' }}
                >
                  <Stack direction="row" spacing={1.25} alignItems="center" flexWrap="wrap">
                    <Typography variant="subtitle1" fontWeight={700}>{panel.testName}</Typography>
                    {panel.testCode && <Chip size="small" variant="outlined" label={panel.testCode} />}
                    <Chip
                      size="small"
                      label={formatStatusLabel(panel.resultStatus)}
                      color={
                        panel.resultStatus === 'AUTHORIZED'
                          ? 'success'
                          : panel.resultStatus === 'SUBMITTED' || panel.resultStatus === 'APPROVED'
                            ? 'info'
                            : 'default'
                      }
                    />
                    <Typography variant="caption" color="text.secondary">
                      {panel.parameters.length} parameter(s)
                    </Typography>
                  </Stack>
                  <IconButton
                    size="small"
                    aria-label={isCollapsed ? `Expand ${panel.testName}` : `Collapse ${panel.testName}`}
                    onClick={() =>
                      setCollapsedPanels(prev => ({ ...prev, [panel.orderItemId]: !prev[panel.orderItemId] }))
                    }
                  >
                    {isCollapsed ? <ChevronDown size={18} /> : <ChevronUp size={18} />}
                  </IconButton>
                </Stack>

                <Collapse in={!isCollapsed} unmountOnExit={false}>
                  <Box sx={{ overflowX: 'auto', maxHeight: 520 }}>
                    <Table stickyHeader size="small" className="enterprise-table">
                      <TableHead>
                        <TableRow>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 180 }}>Parameter</TableCell>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 185 }}>Result value</TableCell>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 100 }}>Unit</TableCell>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 145 }}>Reference range</TableCell>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 155 }}>Flag</TableCell>
                          <TableCell sx={{ fontWeight: 700, bgcolor: '#f8fafc', minWidth: 165 }}>Remark</TableCell>
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {panel.parameters.map(param => {
                          const state = getParamState(param)
                          const rowErr = fieldErrors[param.parameterId]
                          const paramType = (param.parameterType || 'NUMERIC').toUpperCase()
                          const isQualitativeSelect =
                            paramType === 'QUALITATIVE' &&
                            Array.isArray(param.allowedOptions) &&
                            param.allowedOptions.length > 0
                          const currentIndex = flatInputIndex++
                          const flagTone =
                            state.flag === 'HIGH' || state.flag === 'ABNORMAL' || state.flag === 'CRITICAL'
                              ? 'error'
                              : state.flag === 'LOW'
                                ? 'warning'
                                : state.flag === 'NORMAL'
                                  ? 'success'
                                  : 'default'

                          return (
                            <TableRow
                              key={param.parameterId}
                              sx={{
                                bgcolor: rowErr ? '#fef2f2' : undefined,
                                '&:hover': { bgcolor: rowErr ? '#fee2e2' : '#f8fafc' },
                              }}
                            >
                              <TableCell>
                                <Typography variant="body2" fontWeight={700}>{param.name}</Typography>
                                {paramType !== 'NUMERIC' && (
                                  <Typography variant="caption" color="text.secondary">{paramType}</Typography>
                                )}
                              </TableCell>
                              <TableCell>
                                {isQualitativeSelect ? (
                                  <TextField
                                    select
                                    size="small"
                                    fullWidth
                                    disabled={panelLocked}
                                    error={!!rowErr}
                                    helperText={rowErr || ''}
                                    value={state.value}
                                    onChange={e => updateParamValue(param, e.target.value)}
                                    sx={{ '& .MuiOutlinedInput-root': { borderRadius: '999px', bgcolor: '#fff' } }}
                                  >
                                    <MenuItem value="">Select</MenuItem>
                                    {(param.allowedOptions || []).map(opt => (
                                      <MenuItem key={opt} value={opt}>{opt}</MenuItem>
                                    ))}
                                  </TextField>
                                ) : (
                                  <TextField
                                    size="small"
                                    fullWidth
                                    placeholder="Enter"
                                    disabled={panelLocked}
                                    error={!!rowErr}
                                    helperText={rowErr || ''}
                                    value={state.value}
                                    inputRef={el => {
                                      inputRefs.current[currentIndex] = el
                                    }}
                                    inputProps={{
                                      'aria-label': paramType === 'NUMERIC' || paramType === 'CALCULATED' ? 'Numeric' : param.name,
                                      inputMode: paramType === 'NUMERIC' ? 'decimal' : 'text',
                                    }}
                                    onKeyDown={e => handleEnterAdvance(currentIndex, e)}
                                    onChange={e => updateParamValue(param, e.target.value)}
                                    sx={{
                                      minWidth: 145,
                                      '& .MuiOutlinedInput-root': { borderRadius: '999px', bgcolor: '#fff' },
                                    }}
                                  />
                                )}
                              </TableCell>
                              <TableCell>
                                <Typography variant="body2" color="text.secondary">{param.unit || '-'}</Typography>
                              </TableCell>
                              <TableCell>
                                <Typography variant="body2" color="text.secondary">
                                  {param.referenceDisplay || 'Lab configured'}
                                </Typography>
                              </TableCell>
                              <TableCell>
                                <Stack direction="row" spacing={0.75} alignItems="center">
                                  <TextField
                                    select
                                    size="small"
                                    disabled={panelLocked}
                                    value={state.flag || 'PENDING'}
                                    onChange={e => updateParamField(param.parameterId, 'flag', e.target.value)}
                                    sx={{ minWidth: 105 }}
                                  >
                                    <MenuItem value="PENDING">Pending</MenuItem>
                                    <MenuItem value="NORMAL">Normal</MenuItem>
                                    <MenuItem value="LOW">Low</MenuItem>
                                    <MenuItem value="HIGH">High</MenuItem>
                                    <MenuItem value="ABNORMAL">Abnormal</MenuItem>
                                    <MenuItem value="CRITICAL">Critical</MenuItem>
                                  </TextField>
                                  <Chip size="small" label={state.flag || 'PENDING'} color={flagTone} />
                                </Stack>
                              </TableCell>
                              <TableCell>
                                <TextField
                                  size="small"
                                  fullWidth
                                  disabled={panelLocked}
                                  placeholder="Optional note"
                                  value={state.remark}
                                  onChange={e => updateParamField(param.parameterId, 'remark', e.target.value)}
                                />
                              </TableCell>
                            </TableRow>
                          )
                        })}
                        {panel.parameters.length === 0 && (
                          <TableRow>
                            <TableCell colSpan={6}>
                              <Typography variant="body2" color="text.secondary">
                                No parameters configured for this test yet. Add parameters in Test catalog first.
                              </Typography>
                            </TableCell>
                          </TableRow>
                        )}
                      </TableBody>
                    </Table>
                  </Box>

                  <Box sx={{ p: 2, borderTop: '1px solid #e2e8f0', bgcolor: '#fcfcfd' }}>
                    <TextField
                      size="small"
                      fullWidth
                      multiline
                      minRows={2}
                      disabled={panelLocked}
                      label={panelIdx === 0 ? 'Professional comment' : `Professional comment (${panel.testName})`}
                      value={panelComment}
                      onChange={e => {
                        setCommentEdits(prev => ({ ...prev, [panel.orderItemId]: e.target.value }))
                        setDirty(true)
                      }}
                      placeholder="Observations or clinical interpretation printed on the report"
                    />
                  </Box>
                </Collapse>
              </Card>
            )
          })}

          {/* Sticky Action Footer Bar */}
          <Card variant="outlined" sx={{ borderRadius: 3, bgcolor: '#f8fafc' }}>
            <CardContent sx={{ py: 1.75 }}>
              <Stack direction="row" gap={1.25} flexWrap="wrap" alignItems="center" justifyContent="space-between">
                <Stack direction="row" gap={1} flexWrap="wrap">
                  <Button
                    variant="outlined"
                    disabled={!orderId || allAuthorized || busy}
                    onClick={() => {
                      if (validateClientSide(false)) saveDraftMutation.mutate()
                    }}
                  >
                    Save draft
                  </Button>
                  <Button
                    variant="outlined"
                    startIcon={<CheckCircle2 size={16} />}
                    disabled={!orderId || busy}
                    onClick={() => {
                      if (validateClientSide(true)) {
                        setNotice('Validation passed. All required values and precision checks look good.')
                      }
                    }}
                  >
                    Validate results
                  </Button>
                  <Button
                    variant="contained"
                    disabled={!orderId || !sampleReady || allAuthorized || busy}
                    onClick={() => {
                      if (validateClientSide(true)) submitMutation.mutate()
                    }}
                  >
                    Submit for review
                  </Button>
                  {anySubmitted && (
                    <>
                      <Button
                        variant="contained"
                        color="success"
                        disabled={busy}
                        onClick={() => reviewMutation.mutate('APPROVED')}
                      >
                        Approve result
                      </Button>
                      <Button
                        variant="outlined"
                        color="error"
                        disabled={busy}
                        onClick={() => reviewMutation.mutate('CORRECTION_REQUESTED')}
                      >
                        Request correction
                      </Button>
                    </>
                  )}
                  {anyApproved && (
                    <Button
                      variant="contained"
                      color="success"
                      startIcon={<ShieldCheck size={17} />}
                      disabled={busy}
                      onClick={() => authorizeMutation.mutate()}
                    >
                      Authorize result
                    </Button>
                  )}
                </Stack>

                <Stack direction="row" gap={1}>
                  <Button
                    variant="text"
                    startIcon={<Eye size={16} />}
                    disabled={!orderId}
                    onClick={() => setPreviewOpen(true)}
                  >
                    Preview
                  </Button>
                  <Button
                    variant="text"
                    startIcon={<History size={16} />}
                    disabled={!orderId}
                    onClick={() => setRevisionsOpen(prev => !prev)}
                  >
                    Audit trail ({entry?.revisions?.length || 0})
                  </Button>
                </Stack>
              </Stack>
            </CardContent>
          </Card>

          <Collapse in={revisionsOpen}>
            <Card variant="outlined" sx={{ borderRadius: 3 }}>
              <CardContent>
                <Typography variant="subtitle2" fontWeight={700} sx={{ mb: 1 }}>
                  Revision & audit history
                </Typography>
                {(entry?.revisions || []).length === 0 ? (
                  <Typography variant="body2" color="text.secondary">No revisions recorded yet.</Typography>
                ) : (
                  <Stack divider={<Divider />} spacing={1}>
                    {(entry?.revisions || []).map(rev => (
                      <Stack key={rev.id} direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" spacing={0.5}>
                        <Typography variant="body2">
                          <strong>Rev #{rev.revision_number}</strong> · {rev.action}
                          {rev.reason ? ` — ${rev.reason}` : ''}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {rev.actor_name || 'System'} · {String(rev.created_at).slice(0, 19).replace('T', ' ')}
                        </Typography>
                      </Stack>
                    ))}
                  </Stack>
                )}
              </CardContent>
            </Card>
          </Collapse>
        </Stack>
      )}

      {/* Clinical Preview Dialog */}
      <Dialog open={previewOpen} onClose={() => setPreviewOpen(false)} maxWidth="md" fullWidth>
        <DialogTitle>Report preview — {order?.order_number}</DialogTitle>
        <DialogContent dividers>
          {order && (
            <Stack spacing={2}>
              <Stack direction="row" justifyContent="space-between" flexWrap="wrap" gap={1}>
                <Typography variant="body2"><strong>Patient:</strong> {order.patient_name} ({order.patient_number})</Typography>
                <Typography variant="body2"><strong>Sample:</strong> {order.accession_number || '-'} ({formatStatusLabel(order.sample_status)})</Typography>
              </Stack>
              {panels.map(panel => (
                <Box key={panel.orderItemId}>
                  <Typography variant="subtitle2" fontWeight={700} sx={{ mb: 0.75, color: '#0f766e' }}>
                    {panel.testName}
                  </Typography>
                  <Table size="small">
                    <TableHead>
                      <TableRow>
                        <TableCell>Parameter</TableCell>
                        <TableCell>Result</TableCell>
                        <TableCell>Unit</TableCell>
                        <TableCell>Reference</TableCell>
                        <TableCell>Flag</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {panel.parameters.map(param => {
                        const st = getParamState(param)
                        return (
                          <TableRow key={param.parameterId}>
                            <TableCell>{param.name}</TableCell>
                            <TableCell><strong>{st.value || '-'}</strong></TableCell>
                            <TableCell>{param.unit || '-'}</TableCell>
                            <TableCell>{param.referenceDisplay || 'Lab configured'}</TableCell>
                            <TableCell>{st.flag || 'PENDING'}</TableCell>
                          </TableRow>
                        )
                      })}
                    </TableBody>
                  </Table>
                </Box>
              ))}
            </Stack>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPreviewOpen(false)}>Close</Button>
          <Button variant="contained" onClick={() => { setPreviewOpen(false); navigate('/reports') }}>
            Go to Laboratory reports
          </Button>
        </DialogActions>
      </Dialog>

      {/* Amendment Dialog for Finalized Reports */}
      <Dialog open={amendOpen} onClose={() => setAmendOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>Amend finalized results</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
            Finalized reports are immutable. Submitting an amendment records the actor, timestamp, and reason while preserving prior report versions.
          </Typography>
          <TextField
            autoFocus
            fullWidth
            multiline
            minRows={3}
            label="Reason for amendment"
            value={amendReason}
            onChange={e => setAmendReason(e.target.value)}
            placeholder="Describe why this released report is being amended"
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAmendOpen(false)}>Cancel</Button>
          <Button
            variant="contained"
            color="warning"
            disabled={!amendReason.trim() || amendMutation.isPending}
            onClick={() => amendMutation.mutate()}
          >
            Record amendment
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  )
}