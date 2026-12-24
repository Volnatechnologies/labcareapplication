import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  Divider,
  FormControlLabel,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material'
import { Link2, ShieldCheck } from 'lucide-react'
import { api } from '../api'

interface PatientRow {
  id: string
  patient_number: string
  full_name: string
  phone?: string | null
  abha_address?: string | null
  abha_number_masked?: string | null
  abha_link_status?: string | null
  abha_consent_given?: boolean
}

interface AbhaEvent {
  id: string
  correlation_id: string
  event_type: string
  status: string
  mode: string
  created_at: string
  actor_name?: string | null
}

interface AbhaStatusPayload {
  patient: PatientRow
  events: AbhaEvent[]
  mode: string
  productionBlocked: boolean
  healthRecordAutoShare: boolean
}

interface InitiatePayload {
  correlationId: string
  maskedIdentifier: string
  mode: string
  message: string
}

function getErr(reason: unknown, fallback: string): string {
  return (reason as { response?: { data?: { message?: string } } })?.response?.data?.message || fallback
}

export function AbhaLinkingPanel() {
  const queryClient = useQueryClient()

  const [patientId, setPatientId] = useState('')
  const [flowType, setFlowType] = useState('ABHA_DISCOVERY')
  const [abhaIdentifier, setAbhaIdentifier] = useState('')
  const [consentGiven, setConsentGiven] = useState(false)
  const [verificationCode, setVerificationCode] = useState('')
  const [correlationId, setCorrelationId] = useState('')
  const [challengeNote, setChallengeNote] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const patientsQuery = useQuery({
    queryKey: ['patients-for-abha'],
    queryFn: async () => {
      const { data } = await api.get('/patients')
      return (data || []) as PatientRow[]
    },
  })

  const statusQuery = useQuery({
    queryKey: ['patient-abha-status', patientId],
    enabled: !!patientId,
    queryFn: async () => {
      const { data } = await api.get(`/patients/${patientId}/abha`)
      return data as AbhaStatusPayload
    },
  })

  const initiateMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post(`/patients/${patientId}/abha/initiate`, {
        abhaIdentifier: abhaIdentifier.trim(),
        flowType,
        consentGiven,
      })
      return data as InitiatePayload
    },
    onSuccess: data => {
      setCorrelationId(data.correlationId)
      setChallengeNote(data.message)
      setError('')
      setNotice(`Challenge initiated for ${data.maskedIdentifier} (Correlation ID: ${data.correlationId}).`)
      queryClient.invalidateQueries({ queryKey: ['patient-abha-status', patientId] })
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to initiate ABHA verification'))
    },
  })

  const verifyMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post(`/patients/${patientId}/abha/verify`, {
        abhaIdentifier: abhaIdentifier.trim(),
        verificationCode: verificationCode.trim(),
        consentGiven,
        correlationId: correlationId || null,
      })
      return data as { abhaAddress: string; abhaNumberMasked: string; correlationId: string }
    },
    onSuccess: data => {
      setError('')
      setVerificationCode('')
      setChallengeNote('')
      setNotice(`ABHA linked: ${data.abhaAddress} (${data.abhaNumberMasked}). Reports are not auto-shared.`)
      queryClient.invalidateQueries({ queryKey: ['patient-abha-status', patientId] })
      queryClient.invalidateQueries({ queryKey: ['patients-for-abha'] })
      queryClient.invalidateQueries({ queryKey: ['/patients'] })
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'ABHA verification failed'))
      queryClient.invalidateQueries({ queryKey: ['patient-abha-status', patientId] })
    },
  })

  const declineMutation = useMutation({
    mutationFn: async () => {
      const { data } = await api.post(`/patients/${patientId}/abha/decline`, {
        reason: 'Patient opted for normal registration without ABHA',
      })
      return data as { status: string }
    },
    onSuccess: () => {
      setError('')
      setChallengeNote('')
      setCorrelationId('')
      setVerificationCode('')
      setNotice('Recorded ABHA opt-out. Normal patient registration and laboratory workflows continue unaffected.')
      queryClient.invalidateQueries({ queryKey: ['patient-abha-status', patientId] })
      queryClient.invalidateQueries({ queryKey: ['patients-for-abha'] })
      queryClient.invalidateQueries({ queryKey: ['/patients'] })
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to record ABHA decline'))
    },
  })

  const patients = patientsQuery.data || []
  const statusData = statusQuery.data
  const currentStatus = statusData?.patient?.abha_link_status || 'NOT_LINKED'

  const statusColor =
    currentStatus === 'LINKED'
      ? 'success'
      : currentStatus === 'FAILED'
        ? 'error'
        : currentStatus === 'DECLINED'
          ? 'warning'
          : 'default'

  return (
    <Card variant="outlined" className="panel-card" sx={{ mt: 3, borderRadius: 3 }}>
      <CardContent sx={{ p: 2.5 }}>
        <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1} mb={1.5}>
          <Stack direction="row" spacing={1} alignItems="center">
            <Link2 size={18} />
            <Typography fontWeight={800}>Optional ABHA patient linking (ABDM)</Typography>
          </Stack>
          <Chip
            size="small"
            variant="outlined"
            color="warning"
            label="Sandbox stub · Production blocked until ABDM approval"
          />
        </Stack>

        <Alert severity="info" sx={{ mb: 2 }}>
          ABHA linking is <strong>optional</strong>. Normal patient registration remains available offline or when a patient declines. Only masked ABHA identifiers and consent audit records are stored; raw identity numbers and OTPs are never stored, and linking does <strong>not</strong> auto-share reports.
        </Alert>

        {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
        {notice && <Alert severity="success" sx={{ mb: 2 }}>{notice}</Alert>}

        <Stack spacing={2}>
          <TextField
            select
            size="small"
            label="Select registered patient for ABHA linking"
            value={patientId}
            onChange={e => {
              setPatientId(e.target.value)
              setCorrelationId('')
              setChallengeNote('')
              setVerificationCode('')
              setError('')
              setNotice('')
            }}
          >
            <MenuItem value="">Choose a patient</MenuItem>
            {patients.map(p => (
              <MenuItem key={p.id} value={p.id}>
                {p.patient_number} · {p.full_name} ({p.abha_link_status || 'NOT_LINKED'})
              </MenuItem>
            ))}
          </TextField>

          {patientId && statusData && (
            <>
              <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
                <Typography variant="body2" color="text.secondary">
                  ABHA status:
                </Typography>
                <Chip size="small" label={currentStatus} color={statusColor} />
                {statusData.patient.abha_address && (
                  <Typography variant="body2">
                    <strong>{statusData.patient.abha_address}</strong> ({statusData.patient.abha_number_masked})
                  </Typography>
                )}
              </Stack>

              <Divider />

              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' },
                  gap: 2,
                }}
              >
                <TextField
                  select
                  size="small"
                  label="Authorized ABDM flow"
                  value={flowType}
                  onChange={e => setFlowType(e.target.value)}
                >
                  <MenuItem value="ABHA_DISCOVERY">ABHA address discovery / verification</MenuItem>
                  <MenuItem value="ABHA_NUMBER_OTP">ABHA number verification (sandbox stub)</MenuItem>
                </TextField>

                <TextField
                  size="small"
                  label="ABHA address or 14-digit ABHA number"
                  placeholder="patient@sbx"
                  value={abhaIdentifier}
                  onChange={e => setAbhaIdentifier(e.target.value)}
                />
              </Box>

              <FormControlLabel
                control={<Checkbox checked={consentGiven} onChange={e => setConsentGiven(e.target.checked)} />}
                label="Patient was informed of the purpose and gave explicit consent to link their ABHA identity (separate from report sharing)."
              />

              <Stack direction="row" spacing={1.25} flexWrap="wrap">
                <Button
                  variant="outlined"
                  disabled={!abhaIdentifier.trim() || !consentGiven || initiateMutation.isPending}
                  onClick={() => initiateMutation.mutate()}
                >
                  1. Initiate verification
                </Button>
                <Button
                  variant="text"
                  color="warning"
                  disabled={declineMutation.isPending}
                  onClick={() => declineMutation.mutate()}
                >
                  Decline ABHA (continue normally)
                </Button>
              </Stack>

              {challengeNote && (
                <Alert severity="info">
                  {challengeNote}
                </Alert>
              )}

              {correlationId && (
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }}>
                  <TextField
                    size="small"
                    label="Sandbox verification code"
                    placeholder="e.g. 123456 (or EXPIRED / INVALID)"
                    value={verificationCode}
                    onChange={e => setVerificationCode(e.target.value)}
                    sx={{ minWidth: 260 }}
                  />
                  <Button
                    variant="contained"
                    color="success"
                    startIcon={<ShieldCheck size={16} />}
                    disabled={!verificationCode.trim() || !consentGiven || verifyMutation.isPending}
                    onClick={() => verifyMutation.mutate()}
                  >
                    2. Verify & link ABHA
                  </Button>
                </Stack>
              )}

              {statusData.events.length > 0 && (
                <Box sx={{ mt: 1, overflowX: 'auto' }}>
                  <Typography variant="subtitle2" fontWeight={700} mb={1}>
                    ABHA consent & event audit log
                  </Typography>
                  <Table size="small" className="enterprise-table">
                    <TableHead>
                      <TableRow>
                        <TableCell>Correlation ID</TableCell>
                        <TableCell>Event</TableCell>
                        <TableCell>Status</TableCell>
                        <TableCell>Mode</TableCell>
                        <TableCell>Timestamp</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {statusData.events.map(ev => (
                        <TableRow key={ev.id}>
                          <TableCell>{ev.correlation_id}</TableCell>
                          <TableCell>{ev.event_type}</TableCell>
                          <TableCell><Chip size="small" label={ev.status} /></TableCell>
                          <TableCell>{ev.mode}</TableCell>
                          <TableCell>{String(ev.created_at).slice(0, 19).replace('T', ' ')}</TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </Box>
              )}
            </>
          )}
        </Stack>
      </CardContent>
    </Card>
  )
}