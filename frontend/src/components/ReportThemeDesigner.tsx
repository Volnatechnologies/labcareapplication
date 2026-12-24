import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  FormControlLabel,
  MenuItem,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material'
import { Copy, Lock, Printer, RotateCcw } from 'lucide-react'
import { api } from '../api'

interface ThemeStyle {
  themeKey?: string
  fontFamily?: string
  fontSize?: number
  accentColor?: string
  tableHeaderColor?: string
  marginTopMm?: number
  marginRightMm?: number
  marginBottomMm?: number
  marginLeftMm?: number
  patientColumns?: number
  headerText?: string
  reportTitle?: string
  reportSubtitle?: string
  accreditationText?: string
  footerText?: string
  signatureAlignment?: string
  technicianName?: string
  technicianTitle?: string
  showRemarkColumn?: boolean
  showQrCode?: boolean
  showInterpretation?: boolean
  showTechnicianSignatory?: boolean
  logoDataUrl?: string
}

interface TemplateRow {
  id: string
  name: string
  department?: string | null
  template_json: string | { pageSize?: string; style?: ThemeStyle }
  version_number: number
  is_default: boolean
  theme_key?: string | null
  base_theme_key?: string | null
  is_built_in?: boolean
}

interface BuiltInMeta {
  key: string
  label: string
  subtitle: string
  accent: string
  tableHeader: string
  fontFamily: string
  patientColumns: string
}

const BUILT_IN_THEMES: BuiltInMeta[] = [
  {
    key: 'classic_clinical',
    label: 'Classic clinical',
    subtitle: 'Formal rules & serif typography',
    accent: '#1E3A5F',
    tableHeader: '#2C3E50',
    fontFamily: 'Times',
    patientColumns: '4',
  },
  {
    key: 'modern_teal',
    label: 'Modern teal',
    subtitle: 'Coloured clinical banner & panel headers',
    accent: '#167B75',
    tableHeader: '#0F766E',
    fontFamily: 'Helvetica',
    patientColumns: '2',
  },
  {
    key: 'minimal_monochrome',
    label: 'Minimal monochrome',
    subtitle: 'Ink-saving high-contrast layout',
    accent: '#111827',
    tableHeader: '#1F2937',
    fontFamily: 'Helvetica',
    patientColumns: '4',
  },
  {
    key: 'diagnostic_blue',
    label: 'Diagnostic blue',
    subtitle: 'Structured diagnostic blue sections',
    accent: '#1D4ED8',
    tableHeader: '#1E40AF',
    fontFamily: 'Helvetica',
    patientColumns: '2',
  },
]

function getErr(reason: unknown, fallback: string): string {
  return (reason as { response?: { data?: { message?: string } } })?.response?.data?.message || fallback
}

function parseTemplateStyle(row: TemplateRow): ThemeStyle {
  let config: unknown = row.template_json
  if (config && typeof config === 'object' && 'value' in (config as Record<string, unknown>) && typeof (config as Record<string, unknown>).value === 'string') {
    config = (config as Record<string, unknown>).value
  }
  if (typeof config === 'string') {
    try {
      config = JSON.parse(config) as { pageSize?: string; style?: ThemeStyle }
    } catch {
      config = {}
    }
  }
  const parsed = config as { style?: ThemeStyle } | null
  return (parsed && typeof parsed === 'object' ? parsed.style : {}) || {}
}

export function ReportThemeDesigner() {
  const queryClient = useQueryClient()

  const templates = useQuery({
    queryKey: ['report-templates'],
    queryFn: async () => (await api.get('/administration/report-templates')).data as TemplateRow[],
  })

  const [templateId, setTemplateId] = useState('')
  const [themeKey, setThemeKey] = useState('modern_teal')
  const [name, setName] = useState('Standard diagnostic report')
  const [department, setDepartment] = useState('General')
  const [isDefault, setIsDefault] = useState(true)
  const [fontFamily, setFontFamily] = useState('Helvetica')
  const [fontSize, setFontSize] = useState('9')
  const [accentColor, setAccentColor] = useState('#167b75')
  const [tableHeaderColor, setTableHeaderColor] = useState('#304a5e')
  const [marginTopMm, setMarginTopMm] = useState('12.7')
  const [marginRightMm, setMarginRightMm] = useState('12.7')
  const [marginBottomMm, setMarginBottomMm] = useState('12.7')
  const [marginLeftMm, setMarginLeftMm] = useState('12.7')
  const [patientColumns, setPatientColumns] = useState('4')
  const [headerText, setHeaderText] = useState('')
  const [reportSubtitle, setReportSubtitle] = useState('Advanced Pathology & Clinical Laboratory')
  const [accreditationText, setAccreditationText] = useState('ISO 15189 Accredited')
  const [footerText, setFooterText] = useState('')
  const [signatureAlignment, setSignatureAlignment] = useState('RIGHT')
  const [technicianName, setTechnicianName] = useState('Lab Technician')
  const [technicianTitle, setTechnicianTitle] = useState('Laboratory Technician')
  const [showRemarkColumn, setShowRemarkColumn] = useState(true)
  const [showQrCode, setShowQrCode] = useState(true)
  const [showInterpretation, setShowInterpretation] = useState(true)
  const [showTechnicianSignatory, setShowTechnicianSignatory] = useState(true)
  const [logoDataUrl, setLogoDataUrl] = useState('')

  function handleLogoUpload(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file) return
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) {
      setError('Logo must be a PNG, JPG, or WebP image.')
      return
    }
    if (file.size > 512 * 1024) {
      setError('Logo file must be 500 KB or smaller.')
      return
    }
    setError('')
    const reader = new FileReader()
    reader.onload = () => {
      if (typeof reader.result === 'string') setLogoDataUrl(reader.result)
    }
    reader.readAsDataURL(file)
    e.target.value = ''
  }
  const [selectedElement, setSelectedElement] = useState('Laboratory information')
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')

  const logo = useQuery({
    queryKey: ['report-logo'],
    queryFn: async () => {
      const { data } = await api.get('/administration/report-logo', { responseType: 'blob' })
      return URL.createObjectURL(data)
    },
    retry: false,
  })
  const logoPreview = logo.data || ''
  useEffect(() => () => {
    if (logo.data) URL.revokeObjectURL(logo.data)
  }, [logo.data])

  const rows = templates.data || []

  const stylePayload: ThemeStyle = {
    themeKey,
    fontFamily,
    fontSize: Number(fontSize),
    accentColor,
    tableHeaderColor,
    marginTopMm: Number(marginTopMm),
    marginRightMm: Number(marginRightMm),
    marginBottomMm: Number(marginBottomMm),
    marginLeftMm: Number(marginLeftMm),
    patientColumns: Number(patientColumns),
    reportTitle: 'LABORATORY REPORT',
    headerText,
    reportSubtitle,
    accreditationText,
    footerText,
    signatureAlignment,
    technicianName,
    technicianTitle,
    showRemarkColumn,
    showQrCode,
    showInterpretation,
    showTechnicianSignatory,
    logoDataUrl: logoDataUrl.trim(),
  }

  const save = useMutation({
    mutationFn: async () => {
      const request = {
        name,
        department,
        isDefault,
        themeKey,
        configuration: { pageSize: 'A4', style: stylePayload },
      }
      return templateId
        ? (await api.put(`/administration/report-templates/${templateId}`, request)).data
        : (await api.post('/administration/report-templates', request)).data
    },
    onSuccess: async () => {
      setNotice('Report template saved to PostgreSQL.')
      setError('')
      await templates.refetch()
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to save report template'))
    },
  })

  const duplicateMutation = useMutation({
    mutationFn: async (id: string) =>
      (await api.post(`/administration/report-templates/${id}/duplicate`)).data as { id: string; name: string },
    onSuccess: async data => {
      setNotice(`Duplicated template as "${data.name}".`)
      setError('')
      const refreshed = await templates.refetch()
      const created = (refreshed.data || []).find(item => item.id === data.id)
      if (created) applyRowToEditor(created)
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to duplicate template'))
    },
  })

  const resetMutation = useMutation({
    mutationFn: async (id: string) =>
      (await api.post(`/administration/report-templates/${id}/reset`)).data,
    onSuccess: async () => {
      setNotice('Theme reset to built-in default configuration.')
      setError('')
      const refreshed = await templates.refetch()
      const current = (refreshed.data || []).find(item => item.id === templateId)
      if (current) applyRowToEditor(current)
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to reset template'))
    },
  })

  const uploadLogo = useMutation({
    mutationFn: async (file: File) => {
      const body = new FormData()
      body.append('file', file)
      return (await api.post('/administration/report-logo', body)).data
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['report-logo'] })
      setNotice('Laboratory logo uploaded to local application storage.')
      setError('')
    },
    onError: reason => {
      setNotice('')
      setError(getErr(reason, 'Unable to upload logo. Use PNG or JPEG within size limits.'))
    },
  })

  function applyRowToEditor(row: TemplateRow) {
    setTemplateId(row.id)
    setName(row.name)
    setDepartment(row.department || '')
    setIsDefault(Boolean(row.is_default))
    const saved = parseTemplateStyle(row)
    setThemeKey(row.theme_key || saved.themeKey || 'modern_teal')
    setFontFamily(saved.fontFamily || 'Helvetica')
    setFontSize(String(saved.fontSize ?? 9))
    setAccentColor(saved.accentColor || '#167b75')
    setTableHeaderColor(saved.tableHeaderColor || '#304a5e')
    setMarginTopMm(String(saved.marginTopMm ?? 12.7))
    setMarginRightMm(String(saved.marginRightMm ?? 12.7))
    setMarginBottomMm(String(saved.marginBottomMm ?? 12.7))
    setMarginLeftMm(String(saved.marginLeftMm ?? 12.7))
    setPatientColumns(String(saved.patientColumns ?? 4))
    setHeaderText(saved.headerText || '')
    setReportSubtitle(saved.reportSubtitle ?? 'Advanced Pathology & Clinical Laboratory')
    setAccreditationText(saved.accreditationText ?? 'ISO 15189 Accredited')
    setFooterText(saved.footerText || '')
    setSignatureAlignment(saved.signatureAlignment || 'RIGHT')
    setTechnicianName(saved.technicianName ?? 'Lab Technician')
    setTechnicianTitle(saved.technicianTitle ?? 'Laboratory Technician')
    setShowRemarkColumn(saved.showRemarkColumn !== false)
    setShowQrCode(saved.showQrCode !== false)
    setShowInterpretation(saved.showInterpretation !== false)
    setShowTechnicianSignatory(saved.showTechnicianSignatory !== false)
    setLogoDataUrl(saved.logoDataUrl || '')
  }

  function chooseTemplate(id: string) {
    if (!id) {
      newTemplate()
      return
    }
    const row = rows.find(item => item.id === id)
    if (row) applyRowToEditor(row)
  }

  function selectBuiltInTheme(meta: BuiltInMeta) {
    const existing = rows.find(
      item => (item.theme_key || '').toLowerCase() === meta.key && item.is_built_in
    )
    if (existing) {
      applyRowToEditor(existing)
      return
    }
    setThemeKey(meta.key)
    setFontFamily(meta.fontFamily)
    setAccentColor(meta.accent)
    setTableHeaderColor(meta.tableHeader)
    setPatientColumns(meta.patientColumns)
  }

  function newTemplate() {
    setTemplateId('')
    setThemeKey('modern_teal')
    setName('New diagnostic report')
    setDepartment('General')
    setIsDefault(false)
    setFontFamily('Helvetica')
    setFontSize('9')
    setAccentColor('#167b75')
    setTableHeaderColor('#304a5e')
    setMarginTopMm('12.7')
    setMarginRightMm('12.7')
    setMarginBottomMm('12.7')
    setMarginLeftMm('12.7')
    setPatientColumns('4')
    setHeaderText('')
    setReportSubtitle('Advanced Pathology & Clinical Laboratory')
    setAccreditationText('ISO 15189 Accredited')
    setFooterText('')
    setSignatureAlignment('RIGHT')
    setTechnicianName('Lab Technician')
    setTechnicianTitle('Laboratory Technician')
    setShowRemarkColumn(true)
    setShowQrCode(true)
    setShowInterpretation(true)
    setShowTechnicianSignatory(true)
    setLogoDataUrl('')
  }

  const isMinimal = themeKey === 'minimal_monochrome'
  const previewSignatureAlignment: 'left' | 'center' | 'right' =
    signatureAlignment === 'LEFT' ? 'left' : signatureAlignment === 'CENTER' ? 'center' : 'right'

  return (
    <Box>
      <Box sx={{ mb: 2 }}>
        <Typography variant="h5" fontWeight={700}>Report template designer</Typography>
        <Typography variant="body2" color="text.secondary">
          Four built-in A4 themes with live preview, duplication, safe customization, and built-in reset
        </Typography>
      </Box>

      {notice && <Alert severity="success" sx={{ mb: 2 }}>{notice}</Alert>}
      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      {/* 4 Built-in Theme Thumbnail Gallery */}
      <Box
        sx={{
          display: 'grid',
          gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', lg: 'repeat(4, 1fr)' },
          gap: 2,
          mb: 2.5,
        }}
      >
        {BUILT_IN_THEMES.map(theme => {
          const matchingRow = rows.find(
            item => (item.theme_key || '').toLowerCase() === theme.key && item.is_built_in
          )
          const active = themeKey === theme.key
          return (
            <Card
              key={theme.key}
              variant="outlined"
              onClick={() => selectBuiltInTheme(theme)}
              sx={{
                cursor: 'pointer',
                borderRadius: 3,
                bgcolor: '#f1f7f8',
                borderColor: active ? theme.accent : '#d5e4e6',
                borderWidth: active ? 2 : 1,
                transition: 'border-color 0.15s',
              }}
            >
              <CardContent sx={{ p: 2 }}>
                <Box
                  sx={{
                    bgcolor: '#fff',
                    borderRadius: 2,
                    p: 1.25,
                    mb: 1.5,
                    border: '1px solid #e2e8f0',
                  }}
                >
                  <Box
                    sx={{
                      bgcolor: theme.key === 'minimal_monochrome' ? '#111827' : theme.accent,
                      color: '#fff',
                      px: 1,
                      py: 0.45,
                      borderRadius: 1,
                      fontSize: 9,
                      fontWeight: 800,
                      mb: 1,
                    }}
                  >
                    LABORATORY REPORT
                  </Box>
                  <Typography sx={{ fontSize: 8.5, color: '#334155', lineHeight: 1.4 }}>
                    Patient: Sample patient
                  </Typography>
                  <Typography sx={{ fontSize: 8.5, color: '#64748b', mb: 0.75 }}>
                    Report ID: DEMO-001
                  </Typography>
                  <Box sx={{ bgcolor: '#f1f5f9', px: 0.75, py: 0.3, fontSize: 8, fontWeight: 700, mb: 0.5 }}>
                    Test · Result · Unit
                  </Box>
                  <Typography sx={{ fontSize: 8, color: '#475569' }}>Haemoglobin · 14.2 · g/dL</Typography>
                  <Typography sx={{ fontSize: 8, color: '#475569' }}>WBC Count · 7,800 · cells/uL</Typography>
                </Box>

                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Box>
                    <Typography variant="subtitle2" fontWeight={800} sx={{ color: '#0f2942' }}>
                      {theme.label}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {theme.subtitle}
                    </Typography>
                  </Box>
                  {matchingRow?.is_default && <Chip size="small" color="success" label="Default" />}
                </Stack>
              </CardContent>
            </Card>
          )
        })}
      </Box>

      {/* Main 3-Column Designer Layout */}
      <Box className="designer-layout">
        <Card variant="outlined" className="designer-panel">
          <CardContent>
            <Typography fontWeight={800} mb={1.5}>Report elements</Typography>
            {[
              'Laboratory logo',
              'Laboratory information',
              'Patient details',
              'Doctor details',
              'Sample details',
              'Test result table',
              'Clinical remarks',
              'Authorized signature',
              'Verification metadata',
              'Header',
              'Footer',
            ].map(element => (
              <Button
                key={element}
                size="small"
                fullWidth
                variant={selectedElement === element ? 'contained' : 'text'}
                onClick={() => setSelectedElement(element)}
                sx={{ justifyContent: 'flex-start', mb: 0.5 }}
              >
                {element}
              </Button>
            ))}

            <Divider sx={{ my: 2 }} />
            <Button component="label" variant="outlined" size="small" fullWidth>
              Upload PNG/JPEG logo
              <input
                hidden
                type="file"
                accept="image/png,image/jpeg"
                onChange={e => {
                  const file = e.target.files?.[0]
                  if (file) uploadLogo.mutate(file)
                }}
              />
            </Button>
            {uploadLogo.isPending && <Typography variant="caption">Uploading...</Typography>}

            <Divider sx={{ my: 2 }} />
            <Stack direction="row" spacing={0.75} alignItems="flex-start">
              <Lock size={14} style={{ marginTop: 2, flexShrink: 0 }} />
              <Typography variant="caption" color="text.secondary">
                Mandatory clinical fields (patient identifiers, parameter results, units, and reference ranges) are locked and cannot be hidden.
              </Typography>
            </Stack>
          </CardContent>
        </Card>

        {/* Live A4 Preview */}
        <Card variant="outlined" className="designer-panel">
          <CardContent>
            <Stack direction="row" justifyContent="space-between" alignItems="center" mb={2}>
              <Typography fontWeight={800}>A4 preview</Typography>
              <Button size="small" startIcon={<Printer size={15} />} onClick={() => window.print()}>
                Print preview
              </Button>
            </Stack>

            <Box
              className="report-canvas"
              style={{
                fontFamily,
                fontSize: `${fontSize}px`,
                paddingTop: `${marginTopMm}mm`,
                paddingRight: `${marginRightMm}mm`,
                paddingBottom: `${marginBottomMm}mm`,
                paddingLeft: `${marginLeftMm}mm`,
              }}
            >
              <Stack direction="row" justifyContent="space-between" alignItems="center" spacing={1} mb={1}>
                <Box sx={{ width: 88 }}>
                  {logoPreview && (
                    <Box
                      component="img"
                      src={logoPreview}
                      alt="Laboratory logo"
                      sx={{ maxWidth: 86, maxHeight: 42, objectFit: 'contain', display: 'block' }}
                    />
                  )}
                </Box>
                <Box sx={{ flex: 1, textAlign: 'center' }}>
                  {logoDataUrl && (
                    <Box
                      component="img"
                      src={logoDataUrl}
                      alt="Laboratory logo"
                      sx={{ maxHeight: 44, maxWidth: 150, objectFit: 'contain', mb: 0.75, display: 'block', mx: 'auto' }}
                    />
                  )}
                  <Typography
                    variant="h6"
                    fontWeight={850}
                    sx={{ color: isMinimal ? '#111827' : accentColor, lineHeight: 1.2 }}
                  >
                    {headerText || 'LABORATORY NAME'}
                  </Typography>
                  {reportSubtitle && (
                    <Typography variant="caption" display="block" color="text.secondary">
                      {reportSubtitle}
                    </Typography>
                  )}
                </Box>
                <Box sx={{ width: 88, textAlign: 'right' }}>
                  {accreditationText && (
                    <Typography variant="caption" fontWeight={700} color="text.secondary">
                      {accreditationText}
                    </Typography>
                  )}
                </Box>
              </Stack>

              <Box
                sx={{
                  bgcolor: isMinimal ? '#fff' : accentColor,
                  color: isMinimal ? '#111827' : '#fff',
                  borderTop: isMinimal ? '1.5px solid #111827' : 'none',
                  borderBottom: isMinimal ? '1.5px solid #111827' : 'none',
                  py: 0.75,
                  px: 1.5,
                  textAlign: 'center',
                  fontWeight: 800,
                  letterSpacing: 0.8,
                  my: 1.25,
                }}
              >
                LABORATORY REPORT
              </Box>

              <Box
                sx={{
                  border: '1px solid #cbd5e1',
                  borderRadius: 1,
                  p: 1,
                  mb: 1.5,
                  display: 'grid',
                  gridTemplateColumns: `repeat(${Number(patientColumns) === 2 ? 2 : 4}, 1fr)`,
                  gap: 0.75,
                }}
              >
                <Box><Typography variant="caption" color="text.secondary">Patient:</Typography> <Typography variant="caption" fontWeight={700}>Sample patient</Typography></Box>
                <Box><Typography variant="caption" color="text.secondary">Report ID:</Typography> <Typography variant="caption" fontWeight={700}>DEMO-001</Typography></Box>
                <Box><Typography variant="caption" color="text.secondary">Age / Sex:</Typography> <Typography variant="caption">35 Yrs / Male</Typography></Box>
                <Box><Typography variant="caption" color="text.secondary">Sample:</Typography> <Typography variant="caption">Whole Blood (EDTA)</Typography></Box>
              </Box>

              <Box
                sx={{
                  bgcolor: isMinimal ? '#fff' : accentColor,
                  color: isMinimal ? '#111827' : '#fff',
                  borderBottom: isMinimal ? '1px solid #111827' : 'none',
                  px: 1,
                  py: 0.5,
                  fontWeight: 800,
                  fontSize: '0.85em',
                }}
              >
                COMPLETE BLOOD COUNT (CBC)
              </Box>

              <Box sx={{ border: '1px solid #cbd5e1', mb: 1.5 }}>
                <Box
                  sx={{
                    display: 'grid',
                    gridTemplateColumns: showRemarkColumn ? '2fr 1fr 0.8fr 1.3fr 0.7fr 1fr' : '2.2fr 1fr 0.9fr 1.4fr 0.8fr',
                    bgcolor: isMinimal ? '#f8fafc' : tableHeaderColor,
                    color: isMinimal ? '#111827' : '#fff',
                    px: 1,
                    py: 0.5,
                    fontWeight: 700,
                    fontSize: '0.8em',
                  }}
                >
                  <span>Parameter</span>
                  <span>Result</span>
                  <span>Unit</span>
                  <span>Reference</span>
                  <span>Flag</span>
                  {showRemarkColumn && <span>Remark</span>}
                </Box>
                {[
                  ['Haemoglobin (Hb)', '14.2', 'g/dL', '13.0 - 17.0', '-', '-'],
                  ['WBC Count', '7,800', 'cells/uL', '4,000 - 11,000', '-', '-'],
                  ['Platelet Count', '2,50,000', 'cells/uL', '1,50,000 - 4,50,000', '-', '-'],
                ].map(r => (
                  <Box
                    key={r[0]}
                    sx={{
                      display: 'grid',
                      gridTemplateColumns: showRemarkColumn ? '2fr 1fr 0.8fr 1.3fr 0.7fr 1fr' : '2.2fr 1fr 0.9fr 1.4fr 0.8fr',
                      px: 1,
                      py: 0.45,
                      borderTop: '1px solid #e2e8f0',
                      fontSize: '0.82em',
                    }}
                  >
                    <strong>{r[0]}</strong>
                    <span>{r[1]}</span>
                    <span>{r[2]}</span>
                    <span>{r[3]}</span>
                    <span>{r[4]}</span>
                    {showRemarkColumn && <span>{r[5]}</span>}
                  </Box>
                ))}
              </Box>

              {showInterpretation && (
                <Box sx={{ bgcolor: isMinimal ? '#fff' : '#f1f7f8', border: '1px solid #cbd5e1', p: 1, mb: 1.5, borderRadius: 1 }}>
                  <Typography variant="caption" fontWeight={800} display="block">Interpretation</Typography>
                  <Typography variant="caption" color="text.secondary">
                    • Complete Blood Count (CBC) values are within configured reference intervals.
                  </Typography>
                </Box>
              )}

              <Stack direction="row" justifyContent="space-between" alignItems="flex-end" mt={2.5} pt={1.5} sx={{ borderTop: '1px solid #e2e8f0' }}>
                <Box>
                  {showQrCode && (
                    <Box sx={{ border: '1px solid #0f172a', width: 34, height: 34, display: 'grid', placeItems: 'center', fontSize: 7, fontWeight: 800 }}>
                      QR
                    </Box>
                  )}
                </Box>
                {showTechnicianSignatory && (
                  <Box sx={{ textAlign: 'center' }}>
                    <Typography variant="caption" fontWeight={700} display="block">{technicianName || 'Lab Technician'}</Typography>
                    <Typography variant="caption" color="text.secondary">{technicianTitle || 'Laboratory Technician'}</Typography>
                  </Box>
                )}
                <Box sx={{ textAlign: previewSignatureAlignment }}>
                  <Typography variant="caption" fontWeight={700} display="block">Authorized signatory</Typography>
                  <Typography variant="caption" color="text.secondary">Consultant Pathologist</Typography>
                </Box>
              </Stack>

              <Stack direction="row" justifyContent="space-between" mt={2} pt={1} sx={{ borderTop: '1px solid #e2e8f0' }}>
                <Typography variant="caption" color="text.secondary">
                  {footerText || 'This is a computer generated report and does not require a physical signature.'}
                </Typography>
                <Typography variant="caption" color="text.secondary">Page 1 of 1</Typography>
              </Stack>
            </Box>
          </CardContent>
        </Card>

        {/* Template Properties Panel */}
        <Card variant="outlined" className="designer-panel">
          <CardContent>
            <Stack spacing={1.5}>
              <Typography fontWeight={800}>Template properties · {selectedElement}</Typography>

              <TextField
                select
                size="small"
                label="Existing templates"
                value={templateId}
                onChange={e => chooseTemplate(e.target.value)}
              >
                <MenuItem value="">New template</MenuItem>
                {rows.map(row => (
                  <MenuItem key={row.id} value={row.id}>
                    {row.name}{row.is_default ? ' (default)' : ''}
                  </MenuItem>
                ))}
              </TextField>

              <Stack direction="row" spacing={1} flexWrap="wrap">
                <Button size="small" onClick={newTemplate}>Create another template</Button>
                {templateId && (
                  <>
                    <Button
                      size="small"
                      startIcon={<Copy size={14} />}
                      disabled={duplicateMutation.isPending}
                      onClick={() => duplicateMutation.mutate(templateId)}
                    >
                      Duplicate
                    </Button>
                    <Button
                      size="small"
                      color="warning"
                      startIcon={<RotateCcw size={14} />}
                      disabled={resetMutation.isPending}
                      onClick={() => resetMutation.mutate(templateId)}
                    >
                      Reset
                    </Button>
                  </>
                )}
              </Stack>

              <TextField size="small" label="Template name" value={name} onChange={e => setName(e.target.value)} />
              <TextField size="small" label="Department" value={department} onChange={e => setDepartment(e.target.value)} />

              <TextField
                select
                size="small"
                label="Font family"
                value={fontFamily}
                onChange={e => setFontFamily(e.target.value)}
              >
                <MenuItem value="Helvetica">Helvetica</MenuItem>
                <MenuItem value="Times">Times</MenuItem>
                <MenuItem value="Courier">Courier</MenuItem>
              </TextField>

              <TextField
                size="small"
                type="number"
                label="Font size"
                value={fontSize}
                onChange={e => setFontSize(e.target.value)}
                inputProps={{ min: 7, max: 14 }}
              />

              <Typography variant="caption" fontWeight={700}>Laboratory logo</Typography>
              <Stack direction="row" gap={1} alignItems="center">
                <Button component="label" size="small" variant="outlined">
                  Upload logo
                  <input type="file" hidden accept="image/png,image/jpeg,image/webp" onChange={handleLogoUpload} />
                </Button>
                {logoDataUrl && (
                  <Button size="small" color="error" onClick={() => setLogoDataUrl('')}>
                    Remove
                  </Button>
                )}
              </Stack>
              <TextField
                size="small"
                label="Logo URL (optional)"
                placeholder="https://... or uploaded image"
                value={logoDataUrl.startsWith('data:') ? '' : logoDataUrl}
                onChange={e => setLogoDataUrl(e.target.value)}
                helperText={logoDataUrl.startsWith('data:') ? 'Uploaded image attached (max 500 KB)' : 'PNG, JPG or WebP'}
              />

              <Stack direction="row" gap={1}>
                <TextField size="small" type="color" label="Accent colour" value={accentColor} onChange={e => setAccentColor(e.target.value)} />
                <TextField size="small" type="color" label="Table header" value={tableHeaderColor} onChange={e => setTableHeaderColor(e.target.value)} />
              </Stack>

              <Typography variant="caption" fontWeight={700}>Page margins (mm)</Typography>
              <Stack direction="row" gap={1}>
                <TextField size="small" type="number" label="Top" value={marginTopMm} onChange={e => setMarginTopMm(e.target.value)} inputProps={{ min: 5, max: 32 }} />
                <TextField size="small" type="number" label="Right" value={marginRightMm} onChange={e => setMarginRightMm(e.target.value)} inputProps={{ min: 5, max: 32 }} />
                <TextField size="small" type="number" label="Bottom" value={marginBottomMm} onChange={e => setMarginBottomMm(e.target.value)} inputProps={{ min: 5, max: 32 }} />
                <TextField size="small" type="number" label="Left" value={marginLeftMm} onChange={e => setMarginLeftMm(e.target.value)} inputProps={{ min: 5, max: 32 }} />
              </Stack>

              <TextField
                select
                size="small"
                label="Patient detail columns"
                value={patientColumns}
                onChange={e => setPatientColumns(e.target.value)}
              >
                <MenuItem value="2">Two columns</MenuItem>
                <MenuItem value="4">Four columns</MenuItem>
              </TextField>

              <TextField size="small" label="Report header text" value={headerText} onChange={e => setHeaderText(e.target.value)} />
              <TextField size="small" label="Laboratory subtitle" value={reportSubtitle} onChange={e => setReportSubtitle(e.target.value)} />
              <TextField size="small" label="Accreditation badge" value={accreditationText} onChange={e => setAccreditationText(e.target.value)} />
              <TextField size="small" label="Report footer text" multiline minRows={2} value={footerText} onChange={e => setFooterText(e.target.value)} />

              <TextField
                select
                size="small"
                label="Signature alignment"
                value={signatureAlignment}
                onChange={e => setSignatureAlignment(e.target.value)}
              >
                <MenuItem value="LEFT">Left</MenuItem>
                <MenuItem value="CENTER">Center</MenuItem>
                <MenuItem value="RIGHT">Right</MenuItem>
              </TextField>

              <Stack direction="row" gap={1}>
                <TextField size="small" label="Technician name" value={technicianName} onChange={e => setTechnicianName(e.target.value)} />
                <TextField size="small" label="Technician title" value={technicianTitle} onChange={e => setTechnicianTitle(e.target.value)} />
              </Stack>

              <Divider />
              <FormControlLabel control={<Switch size="small" checked={showRemarkColumn} onChange={e => setShowRemarkColumn(e.target.checked)} />} label="Show remark column" />
              <FormControlLabel control={<Switch size="small" checked={showInterpretation} onChange={e => setShowInterpretation(e.target.checked)} />} label="Show interpretation box" />
              <FormControlLabel control={<Switch size="small" checked={showQrCode} onChange={e => setShowQrCode(e.target.checked)} />} label="Show verification QR" />
              <FormControlLabel control={<Switch size="small" checked={showTechnicianSignatory} onChange={e => setShowTechnicianSignatory(e.target.checked)} />} label="Show technician signatory" />
              <FormControlLabel control={<Switch checked={isDefault} onChange={e => setIsDefault(e.target.checked)} />} label="Default template" />

              <Button
                variant="contained"
                disabled={!name.trim() || save.isPending}
                onClick={() => save.mutate()}
              >
                {save.isPending ? 'Saving...' : templateId ? 'Save template version' : 'Save template'}
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </Box>

      {/* Saved Templates Table */}
      {rows.length > 0 && (
        <Card variant="outlined" className="panel-card mt-16">
          <CardContent>
            <Typography fontWeight={800} mb={1}>Saved templates</Typography>
            <Table size="small" className="enterprise-table">
              <TableHead>
                <TableRow>
                  <TableCell>Name</TableCell>
                  <TableCell>Department</TableCell>
                  <TableCell>Theme</TableCell>
                  <TableCell>Version</TableCell>
                  <TableCell>Status</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map(row => (
                  <TableRow
                    key={row.id}
                    onClick={() => chooseTemplate(row.id)}
                    hover
                    sx={{ cursor: 'pointer' }}
                  >
                    <TableCell>{row.name}</TableCell>
                    <TableCell>{row.department || '-'}</TableCell>
                    <TableCell>{row.theme_key || 'custom'}</TableCell>
                    <TableCell>{row.version_number}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={row.is_default ? 'DEFAULT' : row.is_built_in ? 'BUILT-IN' : 'SAVED'}
                        color={row.is_default ? 'success' : 'default'}
                      />
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </CardContent>
        </Card>
      )}
    </Box>
  )
}