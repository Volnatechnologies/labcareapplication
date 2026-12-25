import { useMemo, useState, type ReactNode, useEffect } from 'react'
import {
  Alert, AppBar, Avatar, Badge, Box, Button, Card, CardContent, Chip, CssBaseline,
  Dialog, DialogActions, DialogContent, DialogTitle, Divider, Drawer, IconButton,
  List, ListItemButton, ListItemIcon, ListItemText, Menu, MenuItem, Skeleton, Stack,
  Table, TableBody, TableCell, TableHead, TableRow, TextField, Toolbar, Tooltip, Typography
  , Switch, FormControlLabel
} from '@mui/material'
import {
  Activity, BarChart3, Bell, ChevronLeft, ChevronRight, ClipboardCheck, CreditCard,
  FlaskConical, HeartPulse, LayoutDashboard, Menu as MenuIcon, Plus,
  Printer, ReceiptIndianRupee, Search, Stethoscope, TrendingUp,
  UserCog, UserRound, Users, Warehouse, X, CalendarDays, LogOut, RefreshCw,
  CircleDollarSign, FileText, TestTube2, ScanBarcode, ShieldCheck,
  DatabaseBackup, ClipboardList, Building2, Landmark
} from 'lucide-react'
import { Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ResultEntryWorkspace } from './components/ResultEntryWorkspace'
import { SubscriptionWorkspace } from './components/SubscriptionWorkspace'
import { AbhaLinkingPanel } from './components/AbhaLinkingPanel'
import { ReportThemeDesigner } from './components/ReportThemeDesigner'
import { api, login, register } from './api'

const drawerWidth = 256

const money = (value: unknown) =>
  new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 })
    .format(Number(value || 0))

function StatusChip({ value }: { value?: unknown }) {
  const text = String(value ?? 'UNKNOWN')
  const key = text.toUpperCase()
  const color = key.includes('PAID') || key.includes('AUTHORIZED') || key.includes('APPROVED') || key.includes('RECEIVED') || key.includes('COLLECTED')
    ? 'success' : key.includes('PENDING') || key.includes('PARTIAL') || key.includes('SUBMITTED')
      ? 'warning' : key.includes('CANCEL') || key.includes('CORRECT') ? 'error' : 'default'
  return <Chip size="small" label={text.replaceAll('_', ' ')} color={color} variant={color === 'default' ? 'outlined' : 'filled'} />
}

function PageHeader({ title, subtitle, action }: { title: string; subtitle?: string; action?: ReactNode }) {
  return (
    <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ xs: 'stretch', sm: 'center' }} mb={3} gap={2}>
      <Box>
        <Typography variant="h5" component="h1" fontWeight={800}>{title}</Typography>
        {subtitle && <Typography variant="body2" color="text.secondary" mt={0.5}>{subtitle}</Typography>}
      </Box>
      {action}
    </Stack>
  )
}

function EmptyState({ icon, title, description, action }: { icon: ReactNode; title: string; description: string; action?: ReactNode }) {
  return (
    <Box className="empty-state">
      <Box className="empty-icon">{icon}</Box>
      <Typography fontWeight={750} mt={1.5}>{title}</Typography>
      <Typography variant="body2" color="text.secondary" textAlign="center" maxWidth={420} mt={0.5}>{description}</Typography>
      {action && <Box mt={2}>{action}</Box>}
    </Box>
  )
}

function MetricCard({ title, value, icon, tone = 'blue', subtitle }: {
  title: string; value: ReactNode; icon: ReactNode; tone?: 'blue'|'green'|'amber'|'red'|'teal'; subtitle?: string
}) {
  return (
    <Card className="metric-card" variant="outlined">
      <CardContent sx={{ p: '18px !important' }}>
        <Stack direction="row" justifyContent="space-between" alignItems="flex-start">
          <Box>
            <Typography variant="body2" color="text.secondary" fontWeight={650}>{title}</Typography>
            <Typography variant="h5" fontWeight={850} mt={0.8}>{value}</Typography>
            {subtitle && <Typography variant="caption" color="text.secondary" mt={0.5} display="block">{subtitle}</Typography>}
          </Box>
          <Box className={`metric-icon tone-${tone}`}>{icon}</Box>
        </Stack>
      </CardContent>
    </Card>
  )
}

function LoginPage() {
  const navigate = useNavigate()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [mode, setMode] = useState<'login'|'register'|'reset'>('login')
  const [resetEmail,setResetEmail]=useState('')
  const [resetToken,setResetToken]=useState('')
  const [newPassword,setNewPassword]=useState('')
  const [notice,setNotice]=useState('')
  const [laboratoryName, setLaboratoryName] = useState('')
  const [branchName, setBranchName] = useState('')
  const [ownerName, setOwnerName] = useState('')

  async function submit() {
    try {
      setError('')
      setNotice('')
      if (mode === 'login') {
        if (!email.trim() || !password) throw new Error('Enter your email address and password')
        await login(email, password)
      } else if (mode === 'register') {
        if (!laboratoryName.trim() || !branchName.trim() || !ownerName.trim()) throw new Error('Complete all laboratory registration fields')
        if (password.length < 12) throw new Error('Password must be at least 12 characters')
        await register({ laboratoryName, branchName, ownerName, email, password })
      }
      else {
        if (resetToken) await api.post('/public/password-reset/complete',{resetToken,newPassword})
        else await api.post('/public/password-reset/request',{email:resetEmail})
      }
      if (mode !== 'reset') navigate('/dashboard')
      else setNotice(resetToken?'Password reset completed.' : 'If the account exists, reset instructions are queued.')
    } catch (reason) {
      const response = (reason as { response?: { data?: { message?: string } } }).response
      const localMessage = reason instanceof Error ? reason.message : ''
      setError(response?.data?.message || localMessage || 'Could not reach the server. Verify that the local application is running.')
    }
  }

  return (
    <Box className="auth-shell">
      <Box className="auth-brand-panel">
        <Box className="auth-brand"><Box className="brand-mark">VL</Box><Box><Typography fontWeight={850}>Volna</Typography><Typography variant="caption" letterSpacing={2}>LABCARE</Typography></Box></Box>
        <Box>
          <Typography variant="h4" fontWeight={850} maxWidth={420}>Laboratory operations, in one secure workspace.</Typography>
          <Typography mt={2} sx={{ opacity: 0.78, maxWidth: 450 }}>Patient operations, laboratory workflow, billing and reporting for diagnostic centres.</Typography>
        </Box>
      </Box>
      <Box className="auth-form-panel">
        <Card variant="outlined" className="auth-card">
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <Typography variant="h5" fontWeight={850}>{mode === 'login' ? 'Welcome back' : mode === 'register' ? 'Register laboratory' : 'Reset password'}</Typography>
            <Typography variant="body2" color="text.secondary" mt={0.5} mb={3}>
              {mode === 'login' ? 'Sign in to your laboratory workspace' : mode === 'register' ? 'Create the first laboratory and branch' : 'Request or complete a password reset'}
            </Typography>
            {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
            {notice && <Alert severity="success" sx={{ mb: 2 }}>{notice}</Alert>}
            <Stack spacing={2}>
              {mode === 'register' && <>
                <TextField label="Laboratory name" value={laboratoryName} onChange={e => setLaboratoryName(e.target.value)} required />
                <TextField label="Branch name" value={branchName} onChange={e => setBranchName(e.target.value)} required />
                <TextField label="Owner name" value={ownerName} onChange={e => setOwnerName(e.target.value)} required />
              </>}
              {mode === 'reset' ? <>
                <TextField label="Account email" type="email" value={resetEmail} onChange={e=>setResetEmail(e.target.value)} />
                <TextField label="Reset token" value={resetToken} onChange={e=>setResetToken(e.target.value)} />
                {resetToken && <TextField label="New password" type="password" value={newPassword} onChange={e=>setNewPassword(e.target.value)} />}
              </> : <>
                <TextField label="Email address" type="email" value={email} onChange={e => setEmail(e.target.value)} required />
                <TextField label="Password" type="password" value={password} onChange={e => setPassword(e.target.value)} required />
              </>}
              <Button variant="contained" size="large" onClick={submit} sx={{ height: 48 }}>
                {mode === 'login' ? 'Sign in' : mode === 'register' ? 'Create laboratory' : resetToken ? 'Complete reset' : 'Send reset request'}
              </Button>
              {mode === 'login' && <Button onClick={() => setMode('reset')}>Forgot password</Button>}
              <Button onClick={() => setMode(mode === 'login' ? 'register' : 'login')}>
                {mode === 'login' ? 'Register laboratory' : 'Back to sign in'}
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </Box>
    </Box>
  )
}

type Column = { key: string; label: string; format?: (value: unknown, row: Record<string, unknown>) => ReactNode }

function DataWorkspace({ title, subtitle, endpoint, columns, createLabel, createFields, searchable = false, editable = false, deletable = false, emptyDescription }: {
  title: string; subtitle?: string; endpoint: string; columns: Column[]; createLabel?: string;
  createFields?: Array<{ name:string; label:string; type?:string; required?:boolean }>; searchable?: boolean; editable?: boolean; deletable?: boolean; emptyDescription?: string
}) {
  const queryClient = useQueryClient()
  const [search, setSearch] = useState('')
  const [sortKey, setSortKey] = useState(columns[0]?.key || '')
  const [ascending, setAscending] = useState(true)
  const [page, setPage] = useState(1)
  const [dialog, setDialog] = useState(false)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [form, setForm] = useState<Record<string,string>>({})
  const [error, setError] = useState('')
  const pageSize = 10
  const list = useQuery({
    queryKey: [endpoint, search],
    queryFn: async () => {
      const suffix = searchable && search.trim() ? `${endpoint.includes('?')?'&':'?'}query=${encodeURIComponent(search.trim())}` : ''
      return (await api.get(`${endpoint}${suffix}`)).data
    },
  })
  const save = useMutation({
    mutationFn: async () => editingId
      ? (await api.put(`${endpoint}/${editingId}`, form)).data
      : (await api.post(endpoint, form)).data,
    onSuccess: () => { queryClient.invalidateQueries({ queryKey:[endpoint] }); setDialog(false); setEditingId(null); setForm({}); setError('') },
    onError: (reason: unknown) => setError((reason as {response?:{data?:{message?:string}}}).response?.data?.message || 'Unable to save record'),
  })
  const remove = useMutation({
    mutationFn: async (id:string) => (await api.delete(`${endpoint}/${id}`)).data,
    onSuccess: () => queryClient.invalidateQueries({ queryKey:[endpoint] }),
  })
  const rows = useMemo(() => ([...(list.data || [])] as Record<string,unknown>[]).sort((a,b) => String(a[sortKey] ?? '').localeCompare(String(b[sortKey] ?? '')) * (ascending ? 1 : -1)), [list.data, sortKey, ascending])
  const pageCount = Math.max(1, Math.ceil(rows.length/pageSize))
  const visible = rows.slice((page-1)*pageSize, page*pageSize)

  return (
    <Box>
      <PageHeader title={title} subtitle={subtitle} action={createLabel && <Button variant="contained" startIcon={<Plus size={17}/>} onClick={() => {setEditingId(null);setForm({});setDialog(true)}}>{createLabel}</Button>} />
      {error && <Alert severity="error" sx={{ mb:2 }}>{error}</Alert>}
      <Card variant="outlined" className="table-card">
        <CardContent sx={{ p:'0 !important' }}>
          <Stack direction={{xs:'column',sm:'row'}} justifyContent="space-between" alignItems={{xs:'stretch',sm:'center'}} p={2} gap={2}>
            {searchable ? <TextField size="small" placeholder={`Search ${title.toLowerCase()}...`} value={search} onChange={e=>{setSearch(e.target.value);setPage(1)}} InputProps={{startAdornment:<Search size={16} style={{marginRight:8,color:'#7c8799'}}/>}} sx={{maxWidth:420}} /> : <Box />}
            <Typography variant="caption" color="text.secondary">{rows.length} record{rows.length===1?'':'s'}</Typography>
          </Stack>
          {list.isLoading ? <Box p={2}>{[1,2,3,4,5].map(i=><Skeleton key={i} height={48}/>)}</Box> :
            list.isError ? <Box p={3}><Alert action={<Button color="inherit" size="small" onClick={()=>list.refetch()}>Retry</Button>} severity="error">Unable to load {title.toLowerCase()}.</Alert></Box> :
            rows.length === 0 ? <EmptyState icon={searchable?<Search size={25}/>:<Activity size={25}/>} title={`No ${title.toLowerCase()} found`} description={emptyDescription || `No records are available for ${title.toLowerCase()}. Register or add a new record to begin.`} action={createLabel?<Button variant="contained" startIcon={<Plus size={17}/>} onClick={()=>setDialog(true)}>{createLabel}</Button>:undefined}/> :
            <Box sx={{overflowX:'auto'}}>
              <Table size="small" className="enterprise-table">
                <TableHead><TableRow>{columns.map(c=><TableCell key={c.key}><Button className="sort-button" onClick={()=>{setSortKey(c.key);setAscending(sortKey===c.key?!ascending:true)}}>{c.label}</Button></TableCell>)}<TableCell align="right">Actions</TableCell></TableRow></TableHead>
                <TableBody>{visible.map(row=><TableRow key={String(row.id)}>
                  {columns.map(c=><TableCell key={c.key}>{c.format?c.format(row[c.key],row):(row[c.key]===undefined||row[c.key]===''||row[c.key]==null?'-':String(row[c.key]))}</TableCell>)}
                  <TableCell align="right"><Stack direction="row" justifyContent="flex-end">
                    {editable && <Tooltip title="Edit"><IconButton size="small" onClick={()=>{setEditingId(String(row.id));setForm(Object.fromEntries((createFields||[]).map(f=>[f.name,String(row[f.name]??'')])));setDialog(true)}}><UserCog size={16}/></IconButton></Tooltip>}
                    {deletable && <Tooltip title="Delete"><IconButton size="small" color="error" onClick={()=>{if(window.confirm(`Delete this ${title.toLowerCase().replace(/s$/,'')}?`)) remove.mutate(String(row.id))}}><X size={16}/></IconButton></Tooltip>}
                  </Stack></TableCell>
                </TableRow>)}</TableBody>
              </Table>
            </Box>}
          {rows.length>0 && <Stack direction="row" justifyContent="flex-end" alignItems="center" p={2} gap={1}>
            <Typography variant="caption" color="text.secondary">{(page-1)*pageSize+1}-{Math.min(page*pageSize,rows.length)} of {rows.length}</Typography>
            <IconButton size="small" disabled={page<=1} onClick={()=>setPage(page-1)}><ChevronLeft size={18}/></IconButton>
            <IconButton size="small" disabled={page>=pageCount} onClick={()=>setPage(page+1)}><ChevronRight size={18}/></IconButton>
          </Stack>}
        </CardContent>
      </Card>
      <Dialog open={dialog} onClose={()=>setDialog(false)} fullWidth maxWidth="sm">
        <DialogTitle>{editingId?'Edit':'Add'} {title.replace(/s$/,'')}</DialogTitle>
        <DialogContent><Stack spacing={2} pt={1}>{(createFields||[]).map(f=><TextField key={f.name} fullWidth required={f.required} size="small" label={f.label} type={f.type||'text'} value={form[f.name]||''} onChange={e=>setForm({...form,[f.name]:e.target.value})} InputLabelProps={f.type==='date'?{shrink:true}:undefined}/>)}</Stack></DialogContent>
        <DialogActions><Button onClick={()=>setDialog(false)}>Cancel</Button><Button variant="contained" disabled={save.isPending||((createFields||[]).some(f=>f.required&&!String(form[f.name]||'').trim()))} onClick={()=>save.mutate()}>{save.isPending?'Saving...':'Save record'}</Button></DialogActions>
      </Dialog>
    </Box>
  )
}

function DashboardPage() {
  const navigate = useNavigate()
  const dashboard = useQuery({ queryKey:['dashboard'], queryFn:async()=> (await api.get('/dashboard')).data })
  const d = dashboard.data || {}
  const metrics = [
    ['Patient registrations','todayRegistrations',Users,'blue','Today'],
    ['Test orders','todayOrders',FlaskConical,'teal','Today'],
    ['Samples collected','samplesCollected',ScanBarcode,'green','All statuses'],
    ['Awaiting collection','samplesAwaiting',Activity,'amber','Current queue'],
    ['Pending results','pendingResults',TestTube2,'red','Current queue'],
    ['Reports awaiting','reportsAwaiting',ClipboardCheck,'amber','Authorization queue'],
    ['Completed reports','completedReports',ShieldCheck,'green','Authorized'],
    ['Today revenue','todayRevenue',CircleDollarSign,'blue','Collected today'],
  ] as const
  return (
    <Box>
      <PageHeader title="Good morning" subtitle="Laboratory operations overview" action={
        <Stack direction="row" gap={1}>
          <Button variant="outlined" startIcon={<ReceiptIndianRupee size={17}/>} onClick={()=>navigate('/billing')}>Collect payment</Button>
          <Button variant="contained" startIcon={<Plus size={17}/>} onClick={()=>navigate('/orders')}>New test order</Button>
        </Stack>
      }/>
      {dashboard.isLoading ? <Box className="metric-grid">{[1,2,3,4,5,6,7,8].map(i=><Skeleton key={i} height={118}/>)}</Box> :
        dashboard.isError ? <Alert action={<Button color="inherit" size="small" onClick={()=>dashboard.refetch()} startIcon={<RefreshCw size={15}/>}>Retry</Button>} severity="error">Unable to load operational data.</Alert> :
        <>
          <Box className="metric-grid">{metrics.map(([title,key,Icon,tone,subtitle])=><MetricCard key={title} title={title} value={key==='todayRevenue'?money(d[key]):String(d[key]??0)} icon={<Icon size={20}/>} tone={tone} subtitle={subtitle}/>)}</Box>
          <Box className="dashboard-grid mt-16">
            <Card variant="outlined" className="panel-card"><CardContent>
              <Stack direction="row" justifyContent="space-between" alignItems="center"><Box><Typography fontWeight={800}>Revenue trend</Typography><Typography variant="caption" color="text.secondary">Last 30 days</Typography></Box><TrendingUp size={18} color="#167b75"/></Stack>
              {(d.revenueTrend?.length ? d.revenueTrend : []).length===0 ? <EmptyState icon={<BarChart3 size={24}/>} title="No revenue recorded" description="Payments collected in the last 30 days will appear here."/> :
                <Box className="trend-bars">{d.revenueTrend.map((row:any)=><Tooltip key={row.date} title={`${row.date}: ${money(row.value)}`}><Box className="trend-bar" style={{height:`${Math.max(12,Math.min(100,Number(row.value)/Math.max(...d.revenueTrend.map((r:any)=>Number(r.value)),1)*100))}%`}}/></Tooltip>)}</Box>}
            </CardContent></Card>
            <Card variant="outlined" className="panel-card"><CardContent>
              <Stack direction="row" justifyContent="space-between"><Box><Typography fontWeight={800}>Outstanding payments</Typography><Typography variant="caption" color="text.secondary">Across current invoices</Typography></Box><CircleDollarSign size={18} color="#c27b16"/></Stack>
              <Typography variant="h4" fontWeight={850} mt={2}>{money(d.outstanding)}</Typography>
              <Button size="small" sx={{mt:1}} onClick={()=>navigate('/billing')}>View invoices</Button>
            </CardContent></Card>
            <Card variant="outlined" className="panel-card"><CardContent>
              <Typography fontWeight={800}>Sample processing</Typography>
              <Box mt={2}>{(d.sampleStatus?.length ? d.sampleStatus : []).length===0 ?
                <Typography variant="body2" color="text.secondary">No samples recorded.</Typography> :
                d.sampleStatus.map((row:any)=><Stack key={row.status} direction="row" justifyContent="space-between" py={0.75}><StatusChip value={row.status}/><Typography variant="body2" fontWeight={750}>{row.value}</Typography></Stack>)}
              </Box>
            </CardContent></Card>
          </Box>
          <Box className="operations-grid mt-16">
            <Card variant="outlined" className="panel-card"><CardContent>
              <PageHeader title="Recent test orders" subtitle="Latest laboratory activity" action={<Button size="small" onClick={()=>navigate('/orders')}>View all</Button>}/>
              {(d.recentOrders||[]).length===0 ? <EmptyState icon={<FlaskConical size={24}/>} title="No test orders" description="Create a test order after selecting a patient and tests." action={<Button size="small" variant="outlined" onClick={()=>navigate('/orders')}>Open test orders</Button>}/> :
                <Box className="activity-list">{d.recentOrders.map((row:any)=><Stack key={row.id} direction="row" justifyContent="space-between" alignItems="center" py={1.1}><Box><Typography variant="body2" fontWeight={750}>{row.order_number}</Typography><Typography variant="caption" color="text.secondary">{row.patient_name}</Typography></Box><StatusChip value={row.status}/></Stack>)}</Box>}
            </CardContent></Card>
            <Card variant="outlined" className="panel-card"><CardContent>
              <PageHeader title="Recent payments" subtitle="Latest collections" action={<Button size="small" onClick={()=>navigate('/billing')}>View billing</Button>}/>
              {(d.recentPayments||[]).length===0 ? <EmptyState icon={<CreditCard size={24}/>} title="No payments received" description="Collected invoice payments will appear here."/> :
                <Box className="activity-list">{d.recentPayments.map((row:any)=><Stack key={row.id} direction="row" justifyContent="space-between" alignItems="center" py={1.1}><Box><Typography variant="body2" fontWeight={750}>{row.invoice_number}</Typography><Typography variant="caption" color="text.secondary">{row.method}</Typography></Box><Typography variant="body2" fontWeight={800} color="success.main">{money(row.amount)}</Typography></Stack>)}</Box>}
            </CardContent></Card>
            <Card variant="outlined" className="panel-card"><CardContent>
              <PageHeader title="Upcoming appointments" subtitle="Scheduled patient visits" action={<Button size="small" onClick={()=>navigate('/appointments')}>View all</Button>}/>
              {(d.upcomingAppointments||[]).length===0 ? <EmptyState icon={<CalendarDays size={24}/>} title="No upcoming appointments" description="Scheduled appointments will appear here."/> :
                <Box className="activity-list">{d.upcomingAppointments.map((row:any)=><Stack key={row.id} direction="row" justifyContent="space-between" alignItems="center" py={1.1}><Box><Typography variant="body2" fontWeight={750}>{row.patient_name}</Typography><Typography variant="caption" color="text.secondary">{new Date(row.appointment_at).toLocaleString('en-IN')}</Typography></Box><StatusChip value={row.status}/></Stack>)}</Box>}
            </CardContent></Card>
          </Box>
          <Box className="mt-16"><Card variant="outlined" className="panel-card"><CardContent>
            <PageHeader title="Low-stock alerts" subtitle="Items at or below reorder level"/>
            {(d.lowStock||[]).length===0 ? <EmptyState icon={<Warehouse size={24}/>} title="No low-stock items" description="Items that reach their reorder level will be shown here."/> :
              d.lowStock.map((row:any)=><Stack key={row.id} direction="row" justifyContent="space-between" py={1}><Typography variant="body2" fontWeight={700}>{row.name} <Typography component="span" variant="caption" color="text.secondary">({row.sku})</Typography></Typography><Chip size="small" color="warning" label={`${row.stock_quantity} / ${row.reorder_level}`} /></Stack>)}
          </CardContent></Card></Box>
        </>
      }
    </Box>
  )
}

function PatientsPage() {
  return <Box><DataWorkspace title="Patients" subtitle="Patient records, visits and laboratory history" endpoint="/patients" searchable editable deletable createLabel="Register patient" emptyDescription="No patients have been registered. Create the first patient record to begin orders and billing." createFields={[
    {name:'fullName',label:'Full name',required:true}, {name:'phone',label:'Phone number'}, {name:'sex',label:'Sex'},
    {name:'dateOfBirth',label:'Date of birth',type:'date'}, {name:'email',label:'Email address',type:'email'}, {name:'address',label:'Address'}
  ]} columns={[
    {key:'patient_number',label:'Patient ID'},
    {key:'full_name',label:'Patient name',format:v=><Box><Typography variant="body2" fontWeight={750}>{String(v)}</Typography></Box>},
    {key:'phone',label:'Contact'},
    {key:'sex',label:'Sex'},
    {key:'created_at',label:'Registered',format:v=>v?new Date(String(v)).toLocaleDateString('en-IN'):'-'},
  ]}/><AbhaLinkingPanel /></Box>
}

function DoctorsPage() {
  return <DataWorkspace title="Doctors" subtitle="Referring doctors and clinic directory" endpoint="/doctors" searchable createLabel="Add doctor" emptyDescription="No referring doctors are listed. Add a doctor to associate them with test orders." createFields={[
    {name:'name',label:'Doctor name'}, {name:'specialization',label:'Specialization'}, {name:'clinicName',label:'Clinic'}, {name:'phone',label:'Phone'}, {name:'email',label:'Email',type:'email'}
  ]} columns={[{key:'name',label:'Doctor'},{key:'specialization',label:'Specialization'},{key:'clinic_name',label:'Clinic'},{key:'phone',label:'Phone'}]} />
}

function TestsPage() {
  return <Box><DataWorkspace title="Test catalogue" subtitle="Available diagnostic tests and pricing" endpoint="/tests" searchable editable deletable createLabel="Add test" emptyDescription="No laboratory tests are configured. Add tests before creating an order." createFields={[
    {name:'code',label:'Test code'}, {name:'name',label:'Test name'}, {name:'specimenType',label:'Specimen'}, {name:'turnaroundHours',label:'Turnaround hours',type:'number'}, {name:'price',label:'Price',type:'number'}
  ]} columns={[
    {key:'code',label:'Code'}, {key:'name',label:'Test name'}, {key:'specimen_type',label:'Specimen'},
    {key:'turnaround_hours',label:'Turnaround'}, {key:'price',label:'Price',format:v=>money(v)}, {key:'active',label:'Status',format:v=><StatusChip value={v?'ACTIVE':'INACTIVE'}/>}
  ]}/><TestParameterManager/></Box>
}

function TestParameterManager() {
  const queryClient=useQueryClient()
  const tests=useQuery({queryKey:['/tests'],queryFn:async()=> (await api.get('/tests')).data})
  const [testId,setTestId]=useState('')
  const [name,setName]=useState('')
  const [unit,setUnit]=useState('')
  const [decimalPlaces,setDecimalPlaces]=useState('2')
  const [lowValue,setLowValue]=useState('')
  const [highValue,setHighValue]=useState('')
  const [textualRange,setTextualRange]=useState('')
  const [error,setError]=useState('')
  const [notice,setNotice]=useState('')
  const parameters=useQuery({queryKey:['test-parameters',testId],enabled:!!testId,queryFn:async()=> (await api.get(`/catalogue/parameters/${testId}`)).data})
  const create=useMutation({mutationFn:async()=> {
    const parameter=(await api.post('/catalogue/parameters',{testId,name,unit,decimalPlaces:Number(decimalPlaces)})).data
    if(lowValue||highValue||textualRange) await api.post('/catalogue/reference-ranges',{parameterId:parameter.id,lowValue:lowValue?Number(lowValue):null,highValue:highValue?Number(highValue):null,textualRange:textualRange||null})
    return parameter
  },onSuccess:()=>{setNotice('Parameter saved. Confirm its unit and reference range with qualified laboratory staff.');setError('');setName('');setUnit('');setLowValue('');setHighValue('');setTextualRange('');queryClient.invalidateQueries({queryKey:['test-parameters',testId]})},onError:(reason:unknown)=>setError((reason as {response?:{data?:{message?:string}}}).response?.data?.message||'Unable to save parameter')})
  return <Card variant="outlined" className="panel-card mt-16"><CardContent><Typography fontWeight={800} mb={2}>Test parameters and approved reference ranges</Typography>
    <Alert severity="warning" sx={{mb:2}}>Only configure clinical units and reference ranges approved by your qualified laboratory professional.</Alert>
    {error&&<Alert severity="error" sx={{mb:2}}>{error}</Alert>}{notice&&<Alert severity="success" sx={{mb:2}}>{notice}</Alert>}
    <Stack spacing={2} mb={2}>
      <TextField select size="small" label="Test" value={testId} onChange={e=>setTestId(e.target.value)}>{((tests.data||[]) as any[]).map(t=><MenuItem key={t.id} value={t.id}>{t.code} - {t.name}</MenuItem>)}</TextField>
      <Stack direction={{xs:'column',md:'row'}} gap={1}>
        <TextField fullWidth size="small" label="Parameter name" value={name} onChange={e=>setName(e.target.value)}/>
        <TextField fullWidth size="small" label="Unit" value={unit} onChange={e=>setUnit(e.target.value)}/>
        <TextField size="small" type="number" label="Decimal places" value={decimalPlaces} onChange={e=>setDecimalPlaces(e.target.value)} inputProps={{min:0,max:6}}/>
      </Stack>
      <Stack direction={{xs:'column',md:'row'}} gap={1}>
        <TextField fullWidth size="small" type="number" label="Range lower bound" value={lowValue} onChange={e=>setLowValue(e.target.value)}/>
        <TextField fullWidth size="small" type="number" label="Range upper bound" value={highValue} onChange={e=>setHighValue(e.target.value)}/>
        <TextField fullWidth size="small" label="Textual range" value={textualRange} onChange={e=>setTextualRange(e.target.value)}/>
      </Stack>
      <Button variant="contained" sx={{alignSelf:'flex-start'}} disabled={!testId||!name.trim()||create.isPending} onClick={()=>create.mutate()}>Add parameter</Button>
    </Stack>
    {(parameters.data||[]).length>0&&<Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Parameter</TableCell><TableCell>Unit</TableCell><TableCell>Range (sex/age applies)</TableCell><TableCell>Precision</TableCell></TableRow></TableHead><TableBody>{(parameters.data as any[]).map((p:any)=><TableRow key={`${p.id}-${p.range_sex||''}-${p.age_min_months||''}`}><TableCell>{p.name}</TableCell><TableCell>{p.unit||'-'}</TableCell><TableCell>{p.textual_range||([p.low_value,p.high_value].filter(v=>v!==null&&v!==undefined).join(' - ')||'Not configured')}</TableCell><TableCell>{p.decimal_places}</TableCell></TableRow>)}</TableBody></Table>}
  </CardContent></Card>
}

function OrdersPage() {
  const queryClient=useQueryClient()
  const orders=useQuery({queryKey:['orders'],queryFn:async()=> (await api.get('/orders')).data})
  const patients=useQuery({queryKey:['patients'],queryFn:async()=> (await api.get('/patients')).data})
  const tests=useQuery({queryKey:['tests'],queryFn:async()=> (await api.get('/tests')).data})
  const [open,setOpen]=useState(false)
  const [patientId,setPatientId]=useState('')
  const [testIds,setTestIds]=useState<string[]>([])
  const [notes,setNotes]=useState('')
  const [error,setError]=useState('')
  const createSample=useMutation({mutationFn:async(orderId:string)=>(await api.post(`/orders/${orderId}/samples`)).data,onSuccess:()=>{queryClient.invalidateQueries({queryKey:['samples']});queryClient.invalidateQueries({queryKey:['orders']})},onError:()=>setError('Unable to generate sample for this order')})
  const create=useMutation({mutationFn:async()=> (await api.post('/orders',{patientId,testIds,clinicalNotes:notes})).data,onSuccess:()=>{queryClient.invalidateQueries({queryKey:['orders']});queryClient.invalidateQueries({queryKey:['dashboard']});setOpen(false);setPatientId('');setTestIds([]);setNotes('')},onError:(reason:unknown)=>setError((reason as {response?:{data?:{message?:string}}}).response?.data?.message||'Unable to create order')})
  const rows=(orders.data||[]) as any[]
  return <Box>
    <PageHeader title="Test orders" subtitle="Create and monitor laboratory test orders" action={<Button variant="contained" startIcon={<Plus size={17}/>} onClick={()=>setOpen(true)}>New test order</Button>}/>
    {error&&<Alert severity="error" sx={{mb:2}}>{error}</Alert>}
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {orders.isLoading?<Box p={2}>{[1,2,3,4].map(i=><Skeleton key={i} height={52}/>)}</Box>:rows.length===0?<EmptyState icon={<FlaskConical size={24}/>} title="No test orders" description="Register a patient and select diagnostic tests to create the first order." action={<Button variant="contained" onClick={()=>setOpen(true)}>Create test order</Button>}/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Order</TableCell><TableCell>Patient</TableCell><TableCell>Status</TableCell><TableCell>Created</TableCell><TableCell align="right">Actions</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell><Typography variant="body2" fontWeight={750}>{row.order_number}</Typography></TableCell><TableCell>{row.patient_name}</TableCell><TableCell><StatusChip value={row.status}/></TableCell><TableCell>{row.created_at?new Date(row.created_at).toLocaleString('en-IN'):'-'}</TableCell><TableCell align="right"><Button size="small" disabled={createSample.isPending} onClick={()=>createSample.mutate(row.id)}>Generate sample</Button></TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
    <Dialog open={open} onClose={()=>setOpen(false)} fullWidth maxWidth="sm"><DialogTitle>Create test order</DialogTitle><DialogContent><Stack spacing={2} pt={1}>
      <TextField select size="small" label="Patient" value={patientId} onChange={e=>setPatientId(e.target.value)} required>{((patients.data||[]) as any[]).map(p=><MenuItem key={p.id} value={p.id}>{p.patient_number} - {p.full_name}</MenuItem>)}</TextField>
      <Typography variant="body2" fontWeight={750}>Select tests</Typography>
      <Box className="selection-grid">{((tests.data||[]) as any[]).map(test=><Card key={test.id} variant="outlined" className={testIds.includes(test.id)?'selection-card selected':'selection-card'} onClick={()=>setTestIds(v=>v.includes(test.id)?v.filter(id=>id!==test.id):[...v,test.id])}><CardContent><Typography variant="body2" fontWeight={750}>{test.name}</Typography><Typography variant="caption" color="text.secondary">{test.code} · {money(test.price)}</Typography></CardContent></Card>)}</Box>
      <TextField size="small" label="Clinical notes" multiline minRows={3} value={notes} onChange={e=>setNotes(e.target.value)}/>
    </Stack></DialogContent><DialogActions><Button onClick={()=>setOpen(false)}>Cancel</Button><Button variant="contained" disabled={!patientId||testIds.length===0||create.isPending} onClick={()=>create.mutate()}>{create.isPending?'Creating...':'Create order and invoice'}</Button></DialogActions></Dialog>
  </Box>
}

function AppShell() {
  const navigate=useNavigate()
  const location=useLocation()
  const [mobileOpen,setMobileOpen]=useState(false)
  const [collapsed,setCollapsed]=useState(false)
  const [profileAnchor,setProfileAnchor]=useState<HTMLElement|null>(null)
  const [globalSearch,setGlobalSearch]=useState('')
  const width=collapsed?84:drawerWidth
  const groups=[
    {label:'Overview',items:[{label:'Dashboard',path:'/dashboard',icon:<LayoutDashboard size={19}/>}]},
    {label:'Patient management',items:[
      {label:'Patients',path:'/patients',icon:<Users size={19}/>},{label:'Doctors',path:'/doctors',icon:<Stethoscope size={19}/>},
      {label:'Appointments',path:'/appointments',icon:<CalendarDays size={19}/>}
    ]},
    {label:'Laboratory operations',items:[
      {label:'Test catalogue',path:'/tests',icon:<FlaskConical size={19}/>},{label:'Test orders',path:'/orders',icon:<ClipboardCheck size={19}/>},
      {label:'Sample collection',path:'/samples',icon:<ScanBarcode size={19}/>},{label:'Sample tracking',path:'/sample-tracking',icon:<Activity size={19}/>},
      {label:'Result entry',path:'/results',icon:<TestTube2 size={19}/>},{label:'Report authorization',path:'/reports',icon:<ShieldCheck size={19}/>},
      {label:'Laboratory reports',path:'/laboratory-reports',icon:<FileText size={19}/>}
    ]},
    {label:'Financial management',items:[
      {label:'Billing',path:'/billing',icon:<ReceiptIndianRupee size={19}/>},{label:'Payments',path:'/payments',icon:<CreditCard size={19}/>},
      {label:'Outstanding payments',path:'/outstanding',icon:<CircleDollarSign size={19}/>},
      {label:'Financial reports',path:'/financial-reports',icon:<Landmark size={19}/>}
    ]},
    {label:'Inventory',items:[
      {label:'Stock management',path:'/inventory',icon:<Warehouse size={19}/>},{label:'Suppliers',path:'/suppliers',icon:<Users size={19}/>},
      {label:'Purchase records',path:'/purchases',icon:<ReceiptIndianRupee size={19}/>},{label:'Stock alerts',path:'/stock-alerts',icon:<Activity size={19}/>}
    ]},
    {label:'Administration',items:[
      {label:'Staff management',path:'/administration',icon:<UserCog size={19}/>},{label:'Roles and permissions',path:'/roles',icon:<ShieldCheck size={19}/>},
      {label:'Laboratory profile',path:'/laboratory-profile',icon:<Building2 size={19}/>},{label:'Report template designer',path:'/report-designer',icon:<FileText size={19}/>},
      {label:'Invoice template settings',path:'/invoice-template',icon:<Printer size={19}/>},{label:'WhatsApp settings',path:'/whatsapp-settings',icon:<Bell size={19}/>},
      {label:'Email settings',path:'/email-settings',icon:<Bell size={19}/>},{label:'Delivery history',path:'/delivery-history',icon:<ClipboardList size={19}/>},
      {label:'Audit logs',path:'/audit',icon:<ClipboardList size={19}/>},{label:'Backup and restore',path:'/backup',icon:<DatabaseBackup size={19}/>},
      {label:'Subscription and licensing',path:'/subscription',icon:<HeartPulse size={19}/>},{label:'Application settings',path:'/settings',icon:<Building2 size={19}/>}
    ]}
  ]
  function logout(){api.post('/public/logout',{refreshToken:localStorage.getItem('labcare_refresh')}).catch(()=>{});localStorage.clear();navigate('/login')}
  function runSearch(){const q=globalSearch.trim().toLowerCase();if(!q)return;const match=groups.flatMap(g=>g.items).find(i=>i.label.toLowerCase().includes(q));if(match)navigate(match.path)}
  const drawer=<Box sx={{height:'100%',display:'flex',flexDirection:'column',bgcolor:'#102a43',color:'#dfe8f3'}}>
    <Toolbar sx={{minHeight:'72px !important',px:collapsed?1.5:2.5,justifyContent:collapsed?'center':'flex-start'}}>
      <Box className="brand-mark">VL</Box>{!collapsed&&<Box ml={1.5}><Typography fontWeight={850} color="white" lineHeight={1.1}>Volna</Typography><Typography variant="caption" sx={{letterSpacing:2,color:'#8fb5c2'}}>LABCARE</Typography></Box>}
    </Toolbar><Divider sx={{borderColor:'rgba(255,255,255,.09)'}}/>
    <List sx={{px:collapsed?1:1.25,py:1.5,overflowY:'auto'}}>
      {groups.map(group=><Box key={group.label}>
        {!collapsed&&<Typography className="nav-group-label">{group.label}</Typography>}
        {group.items.map(item=><Tooltip title={collapsed?item.label:''} placement="right" key={item.path}><ListItemButton selected={location.pathname===item.path} onClick={()=>{navigate(item.path);setMobileOpen(false)}} className="nav-item" sx={{justifyContent:collapsed?'center':'flex-start',px:collapsed?1.5:1.25}}>
          <ListItemIcon sx={{minWidth:collapsed?0:38,color:'inherit'}}>{item.icon}</ListItemIcon>{!collapsed&&<ListItemText primary={item.label} primaryTypographyProps={{fontSize:13.5,fontWeight:650}}/>}
        </ListItemButton></Tooltip>)}
      </Box>)}
    </List>
    <Box mt="auto" p={1.25}><ListItemButton className="nav-item" onClick={logout} sx={{justifyContent:collapsed?'center':'flex-start'}}><ListItemIcon sx={{minWidth:collapsed?0:38,color:'inherit'}}><LogOut size={19}/></ListItemIcon>{!collapsed&&<ListItemText primary="Sign out"/>}</ListItemButton></Box>
  </Box>
  return <Box sx={{display:'flex',minHeight:'100vh',bgcolor:'#f4f7fa'}}>
    <CssBaseline/>
    <AppBar position="fixed" elevation={0} className="topbar" sx={{left:{md:width},width:{md:`calc(100% - ${width}px)`}}}>
      <Toolbar sx={{minHeight:'72px !important',gap:2}}>
        <IconButton sx={{display:{md:'none'}}} onClick={()=>setMobileOpen(true)}><MenuIcon size={20}/></IconButton>
        <IconButton className="collapse-button" sx={{display:{xs:'none',md:'inline-flex'}}} onClick={()=>setCollapsed(!collapsed)}>{collapsed?<ChevronRight size={18}/>:<ChevronLeft size={18}/>}</IconButton>
        <Box sx={{display:{xs:'none',sm:'block'}}}><Typography variant="body2" fontWeight={800}>Volna Laboratory</Typography><Typography variant="caption" color="text.secondary">Local workspace</Typography></Box>
        <TextField size="small" placeholder="Search patients, orders, tests..." value={globalSearch} onKeyDown={e=>e.key==='Enter'&&runSearch()} onChange={e=>setGlobalSearch(e.target.value)} InputProps={{startAdornment:<Search size={16} style={{marginRight:8,color:'#7c8799'}}/>}} sx={{ml:{sm:'auto'},width:{xs:'100%',sm:330}}}/>
        <Chip className="system-chip" size="small" label="Local system" icon={<Activity size={13}/>} />
        <IconButton><Badge variant="dot" color="warning"><Bell size={20}/></Badge></IconButton>
        <IconButton onClick={e=>setProfileAnchor(e.currentTarget)}><Avatar sx={{width:34,height:34,bgcolor:'#dff3f0',color:'#167b75',fontSize:13,fontWeight:800}}>{(localStorage.getItem('labcare_name')||'VL').slice(0,2).toUpperCase()}</Avatar></IconButton>
        <Menu anchorEl={profileAnchor} open={!!profileAnchor} onClose={()=>setProfileAnchor(null)}><MenuItem onClick={()=>navigate('/administration')}><UserRound size={16} style={{marginRight:8}}/>Account management</MenuItem><MenuItem onClick={logout}><LogOut size={16} style={{marginRight:8}}/>Sign out</MenuItem></Menu>
      </Toolbar>
    </AppBar>
    <Box component="nav" sx={{width:{md:width},flexShrink:{md:0}}}>
      <Drawer variant="temporary" open={mobileOpen} onClose={()=>setMobileOpen(false)} sx={{display:{xs:'block',md:'none'},'& .MuiDrawer-paper':{width:drawerWidth,border:0}}}>{drawer}</Drawer>
      <Drawer variant="permanent" sx={{display:{xs:'none',md:'block'},'& .MuiDrawer-paper':{width,transition:'width .18s',border:0,overflowX:'hidden'}}} open>{drawer}</Drawer>
    </Box>
    <Box component="main" className="app-main" sx={{ml:{md:0},width:{md:`calc(100% - ${width}px)`}}}>
      <Routes>
        <Route path="/" element={<Navigate to="/dashboard" replace/>}/>
        <Route path="/dashboard" element={<DashboardPage/>}/>
        <Route path="/patients" element={<PatientsPage/>}/>
        <Route path="/doctors" element={<DoctorsPage/>}/>
        <Route path="/appointments" element={<AppointmentsPage/>}/>
        <Route path="/orders" element={<OrdersPage/>}/>
        <Route path="/tests" element={<TestsPage/>}/>
        <Route path="/samples" element={<SamplesPage/>}/>
        <Route path="/sample-tracking" element={<SampleTrackingPage/>}/>
        <Route path="/results" element={<ResultsPage/>}/>
        <Route path="/reports" element={<ReportsPage/>}/>
        <Route path="/laboratory-reports" element={<LaboratoryReportsPage/>}/>
        <Route path="/billing" element={<BillingPage/>}/>
        <Route path="/payments" element={<PaymentsPage/>}/>
        <Route path="/outstanding" element={<OutstandingPaymentsPage/>}/>
        <Route path="/financial-reports" element={<FinancialReportsPage/>}/>
        <Route path="/inventory" element={<InventoryPage/>}/>
        <Route path="/suppliers" element={<SuppliersPage/>}/>
        <Route path="/purchases" element={<PurchaseRecordsPage/>}/>
        <Route path="/stock-alerts" element={<StockAlertsPage/>}/>
        <Route path="/administration" element={<AdministrationPage/>}/>
        <Route path="/roles" element={<RolesPage/>}/>
        <Route path="/laboratory-profile" element={<SettingsPage/>}/>
        <Route path="/report-designer" element={<ReportDesignerPage/>}/>
        <Route path="/invoice-template" element={<InvoiceTemplatePage/>}/>
        <Route path="/whatsapp-settings" element={<WhatsAppSettingsPage/>}/>
        <Route path="/email-settings" element={<EmailSettingsPage/>}/>
        <Route path="/delivery-history" element={<DeliveryHistoryPage/>}/>
        <Route path="/audit" element={<AuditPage/>}/>
        <Route path="/settings" element={<SettingsPage/>}/>
        <Route path="/backup" element={<BackupPage/>}/>
        <Route path="/notifications" element={<NotificationsPage/>}/>
        <Route path="/subscription" element={<SubscriptionPage/>}/>
        <Route path="*" element={<Navigate to="/dashboard" replace/>}/>
      </Routes>
    </Box>
  </Box>
}

function ProtectedApp(){return localStorage.getItem('labcare_token')?<AppShell/>:<Navigate to="/login" replace/>}

function App(){return <Routes><Route path="/login" element={<LoginPage/>}/><Route path="/*" element={<ProtectedApp/>}/></Routes>}

export default App

function ResultsPage() {
  return <ResultEntryWorkspace />
}
function SampleTrackingPage() {
  const samples=useQuery({queryKey:['samples'],queryFn:async()=> (await api.get('/samples')).data})
  const rows=(samples.data||[]) as any[]
  return <Box><PageHeader title="Sample tracking" subtitle="Current specimen lifecycle and timestamps"/>
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {samples.isLoading?<Skeleton height={220}/>:samples.isError?<Alert severity="error">Unable to load sample tracking.</Alert>:rows.length===0?<EmptyState icon={<ScanBarcode size={24}/>} title="No sample activity" description="Generated samples and their collection status will appear here."/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Barcode</TableCell><TableCell>Order</TableCell><TableCell>Specimen</TableCell><TableCell>Status</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell><Typography fontWeight={800}>{row.barcode}</Typography></TableCell><TableCell>{row.order_number}</TableCell><TableCell>{row.specimen_type}</TableCell><TableCell><StatusChip value={row.status}/></TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
  </Box>
}

function LaboratoryReportsPage() {
  return <ReportsPage mode="reports" />
}

function OutstandingPaymentsPage() {
  const invoices=useQuery({queryKey:['invoices'],queryFn:async()=> (await api.get('/invoices')).data})
  const rows=((invoices.data||[]) as any[]).filter(row=>!['PAID','CANCELLED'].includes(row.status))
  return <Box><PageHeader title="Outstanding payments" subtitle="Invoices requiring collection"/>
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {invoices.isLoading?<Skeleton height={220}/>:invoices.isError?<Alert severity="error">Unable to load outstanding invoices.</Alert>:rows.length===0?<EmptyState icon={<CircleDollarSign size={24}/>} title="No outstanding payments" description="All active invoices are settled."/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Invoice</TableCell><TableCell>Patient</TableCell><TableCell>Order</TableCell><TableCell align="right">Outstanding</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell>{row.invoice_number}</TableCell><TableCell>{row.patient_name}</TableCell><TableCell>{row.order_number}</TableCell><TableCell align="right"><Typography fontWeight={800}>{money(Number(row.total||0)-Number(row.paid_amount||0))}</Typography></TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
  </Box>
}

function SuppliersPage() {
  return <DataWorkspace title="Suppliers" subtitle="Laboratory suppliers and purchase contacts" endpoint="/inventory/suppliers" searchable createLabel="Add supplier" emptyDescription="No suppliers are configured." createFields={[
    {name:'name',label:'Supplier name'}, {name:'gstin',label:'GSTIN'}, {name:'phone',label:'Phone'}, {name:'email',label:'Email',type:'email'}, {name:'address',label:'Address'}
  ]} columns={[{key:'name',label:'Supplier'},{key:'gstin',label:'GSTIN'},{key:'phone',label:'Phone'},{key:'email',label:'Email'}]} />
}

function PurchaseRecordsPage() {
  const [open,setOpen]=useState(false)
  const [itemId,setItemId]=useState('')
  const [supplierId,setSupplierId]=useState('')
  const [batchNumber,setBatchNumber]=useState('')
  const [expiryDate,setExpiryDate]=useState('')
  const [quantity,setQuantity]=useState('')
  const [unitCost,setUnitCost]=useState('')
  const items=useQuery({queryKey:['inventory-items'],queryFn:async()=> (await api.get('/inventory/items')).data})
  const suppliers=useQuery({queryKey:['inventory-suppliers'],queryFn:async()=> (await api.get('/inventory/suppliers')).data})
  const save=useMutation({mutationFn:async()=> (await api.post('/inventory/receive',{itemId,supplierId,batchNumber,expiryDate,quantity:Number(quantity),unitCost:Number(unitCost||0)})).data,onSuccess:()=>setOpen(false)})
  return <Box><PageHeader title="Purchase records" subtitle="Receive inventory batches" action={<Button variant="contained" startIcon={<Plus size={17}/>} onClick={()=>setOpen(true)}>Receive stock</Button>}/>
    <Card variant="outlined" className="table-card"><CardContent><EmptyState icon={<ReceiptIndianRupee size={24}/>} title="Stock receipts" description="Use Receive stock to record an inventory purchase and opening batch." action={<Button variant="outlined" onClick={()=>setOpen(true)}>Receive stock</Button>}/></CardContent></Card>
    <Dialog open={open} onClose={()=>setOpen(false)} fullWidth maxWidth="sm"><DialogTitle>Receive stock</DialogTitle><DialogContent><Stack spacing={2} pt={1}>
      <TextField select size="small" label="Inventory item" value={itemId} onChange={e=>setItemId(e.target.value)}>{((items.data||[]) as any[]).map(row=><MenuItem key={row.id} value={row.id}>{row.name}</MenuItem>)}</TextField>
      <TextField select size="small" label="Supplier" value={supplierId} onChange={e=>setSupplierId(e.target.value)}>{((suppliers.data||[]) as any[]).map(row=><MenuItem key={row.id} value={row.id}>{row.name}</MenuItem>)}</TextField>
      <TextField size="small" label="Batch number" value={batchNumber} onChange={e=>setBatchNumber(e.target.value)}/>
      <TextField size="small" label="Expiry date" type="date" InputLabelProps={{shrink:true}} value={expiryDate} onChange={e=>setExpiryDate(e.target.value)}/>
      <TextField size="small" label="Quantity" type="number" value={quantity} onChange={e=>setQuantity(e.target.value)}/>
      <TextField size="small" label="Unit cost" type="number" value={unitCost} onChange={e=>setUnitCost(e.target.value)}/>
    </Stack></DialogContent><DialogActions><Button onClick={()=>setOpen(false)}>Cancel</Button><Button variant="contained" disabled={!itemId||!batchNumber||!quantity||save.isPending} onClick={()=>save.mutate()}>Record receipt</Button></DialogActions></Dialog>
  </Box>
}

function StockAlertsPage() {
  const dashboard=useQuery({queryKey:['dashboard'],queryFn:async()=> (await api.get('/dashboard')).data})
  const rows=(dashboard.data?.lowStock||[]) as any[]
  return <Box><PageHeader title="Stock alerts" subtitle="Items at or below reorder thresholds"/>
    <Card variant="outlined" className="table-card"><CardContent>{dashboard.isLoading?<Skeleton height={220}/>:rows.length===0?<EmptyState icon={<Warehouse size={24}/>} title="No stock alerts" description="Current inventory is above configured reorder levels."/>:<Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Item</TableCell><TableCell>SKU</TableCell><TableCell align="right">Current</TableCell><TableCell align="right">Reorder level</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell>{row.name}</TableCell><TableCell>{row.sku}</TableCell><TableCell align="right">{row.stock_quantity}</TableCell><TableCell align="right">{row.reorder_level}</TableCell></TableRow>)}</TableBody></Table>}</CardContent></Card>
  </Box>
}

function RolesPage() {
  const roles=['Laboratory Owner','Laboratory Administrator','Receptionist','Billing Executive','Phlebotomist','Laboratory Technician','Pathologist','Report Approver','Accountant','Branch Manager']
  return <Box><PageHeader title="Roles and permissions" subtitle="Configured laboratory security roles"/>
    <Card variant="outlined" className="table-card"><CardContent><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Role</TableCell><TableCell>Access scope</TableCell></TableRow></TableHead><TableBody>{roles.map(role=><TableRow key={role}><TableCell><Typography fontWeight={750}>{role}</Typography></TableCell><TableCell>Laboratory tenant and assigned branch</TableCell></TableRow>)}</TableBody></Table></CardContent></Card>
  </Box>
}

function ReportDesignerPage() {
  return <ReportThemeDesigner />
}

function InvoiceTemplatePage() {
  const [prefix,setPrefix]=useState('INV')
  const [notice,setNotice]=useState('')
  const save=useMutation({mutationFn:async()=> (await api.put('/administration/settings',{invoicePrefix:prefix,currency:'INR',timeZone:'Asia/Kolkata',orderPrefix:'ORD',laboratoryName:'Volna Laboratory',address:'',phone:'',email:'',registrationNumber:'',gstin:'',reportHeader:'',reportFooter:'',reportSignatory:'',reportLogoUrl:''})).data,onSuccess:()=>setNotice('Invoice template settings saved.')})
  return <Box><PageHeader title="Invoice template settings" subtitle="Invoice numbering and document configuration"/>{notice&&<Alert severity="success" sx={{mb:2}}>{notice}</Alert>}<Card variant="outlined" className="panel-card"><CardContent><Stack spacing={2}><TextField size="small" label="Invoice prefix" value={prefix} onChange={e=>setPrefix(e.target.value)}/><Button variant="contained" sx={{alignSelf:'flex-start'}} onClick={()=>save.mutate()}>Save settings</Button></Stack></CardContent></Card></Box>
}

function DeliverySettingsForm({channel}:{channel:'whatsapp'|'email'}) {
  const settings=useQuery({queryKey:['delivery-settings'],queryFn:async()=> (await api.get('/administration/delivery')).data})
  const [form,setForm]=useState<Record<string,any>>({})
  const [notice,setNotice]=useState('')
  const save=useMutation({mutationFn:async()=> (await api.put('/administration/delivery',{...settings.data,...form})).data,onSuccess:()=>setNotice('Delivery settings saved.')})
  const whatsapp=channel==='whatsapp'
  return <Card variant="outlined" className="panel-card"><CardContent><Stack spacing={2}>{notice&&<Alert severity="success">{notice}</Alert>}<FormControlLabel control={<Switch checked={Boolean(form[whatsapp?'whatsappEnabled':'emailEnabled'] ?? settings.data?.[whatsapp?'whatsapp_enabled':'email_enabled'])} onChange={e=>setForm({...form,[whatsapp?'whatsappEnabled':'emailEnabled']:e.target.checked})}/>} label={whatsapp?'Enable WhatsApp delivery':'Enable email delivery'}/>{whatsapp?<><TextField size="small" label="Business phone number ID" value={form.whatsappPhoneNumberId ?? settings.data?.whatsapp_phone_number_id ?? ''} onChange={e=>setForm({...form,whatsappPhoneNumberId:e.target.value})}/><TextField size="small" label="Approved message template" value={form.whatsappTemplateName ?? settings.data?.whatsapp_template_name ?? ''} onChange={e=>setForm({...form,whatsappTemplateName:e.target.value})}/></>:<><TextField size="small" label="Sender email" type="email" value={form.emailSender ?? settings.data?.email_sender ?? ''} onChange={e=>setForm({...form,emailSender:e.target.value})}/><TextField size="small" label="Sender display name" value={form.emailSenderName ?? settings.data?.email_sender_name ?? ''} onChange={e=>setForm({...form,emailSenderName:e.target.value})}/><TextField size="small" label="SMTP host" value={form.smtpHost ?? settings.data?.smtp_host ?? ''} onChange={e=>setForm({...form,smtpHost:e.target.value})}/><TextField size="small" label="SMTP username" value={form.smtpUsername ?? settings.data?.smtp_username ?? ''} onChange={e=>setForm({...form,smtpUsername:e.target.value})}/></>}<Button variant="contained" sx={{alignSelf:'flex-start'}} onClick={()=>save.mutate()}>{save.isPending?'Saving...':'Save settings'}</Button></Stack></CardContent></Card>
}

function WhatsAppSettingsPage() {
  return <Box><PageHeader title="WhatsApp settings" subtitle="Official WhatsApp Business configuration"/><Alert severity="info" sx={{mb:2}}>Live delivery requires authorized provider credentials. Credentials are stored only in PostgreSQL and are never included in frontend code.</Alert><DeliverySettingsForm channel="whatsapp"/></Box>
}

function EmailSettingsPage() {
  return <Box><PageHeader title="Email settings" subtitle="Gmail or SMTP report delivery configuration"/><Alert severity="info" sx={{mb:2}}>Configure an authorized Gmail or SMTP account before enabling automatic report delivery.</Alert><DeliverySettingsForm channel="email"/></Box>
}

function DeliveryHistoryPage() {
  return <DataWorkspace title="Delivery history" subtitle="Queued and attempted report notifications" endpoint="/notifications" searchable={false} emptyDescription="No report delivery jobs have been queued." createLabel="Queue test notification" createFields={[
    {name:'recipient',label:'Recipient'}, {name:'channel',label:'Channel (EMAIL or WHATSAPP)'}, {name:'template',label:'Template'}
  ]} columns={[{key:'recipient',label:'Recipient'},{key:'channel',label:'Channel'},{key:'template',label:'Template'},{key:'status',label:'Status',format:v=><StatusChip value={v}/>},{key:'created_at',label:'Queued',format:v=>v?new Date(String(v)).toLocaleString('en-IN'):'-'}]} />
}

function ReportsPage({ mode = 'authorization' }: { mode?: 'authorization' | 'reports' }) {
  const themeTemplates = useQuery({
    queryKey: ['report-templates'],
    queryFn: async () => (await api.get('/administration/report-templates')).data as Array<{ is_default?: boolean; theme_key?: string; template_json?: unknown }>,
  })
  const defaultThemeRow = (themeTemplates.data || []).find(t => t.is_default) || (themeTemplates.data || [])[0]
  const parsedThemeStyle = (() => {
    let raw: unknown = defaultThemeRow?.template_json
    if (raw && typeof raw === 'object' && 'value' in (raw as Record<string, unknown>) && typeof (raw as Record<string, unknown>).value === 'string') {
      raw = (raw as Record<string, unknown>).value
    }
    if (typeof raw === 'string') {
      try { raw = JSON.parse(raw) } catch { raw = {} }
    }
    return ((raw as { style?: { accentColor?: string; tableHeaderColor?: string; themeKey?: string } } | null)?.style) || {}
  })()
  const previewIsMinimal = (defaultThemeRow?.theme_key || parsedThemeStyle.themeKey) === 'minimal_monochrome'
  const previewAccent = previewIsMinimal ? '#111827' : (parsedThemeStyle.accentColor || '#167B75')
  const previewTableHeader = previewIsMinimal ? '#1F2937' : (parsedThemeStyle.tableHeaderColor || '#304A5E')
  const queryClient = useQueryClient()
  const reports = useQuery({ queryKey: ['reports-list'], queryFn: async () => (await api.get('/reports')).data })
  const [orderId, setOrderId] = useState('')
  const [inlinePdfUrl, setInlinePdfUrl] = useState<string | null>(null)
  const [inlinePdfLoading, setInlinePdfLoading] = useState(false)
  const [inlinePdfError, setInlinePdfError] = useState<string | null>(null)
  useEffect(() => {
    if (!orderId) { setInlinePdfUrl(null); setInlinePdfError(null); return }
    let active = true
    let objectUrl: string | null = null
    setInlinePdfLoading(true)
    setInlinePdfError(null)
    api.get(`/reports/${orderId}/preview-pdf`, { responseType: 'blob' })
      .then(res => {
        if (!active) return
        objectUrl = URL.createObjectURL(new Blob([res.data], { type: 'application/pdf' }))
        setInlinePdfUrl(objectUrl)
      })
      .catch(err => {
        if (active) {
          setInlinePdfUrl(null)
          setInlinePdfError(err?.response?.data?.message || err?.message || 'Failed to load PDF preview')
        }
      })
      .finally(() => { if (active) setInlinePdfLoading(false) })
    return () => {
      active = false
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [orderId, defaultThemeRow?.theme_key])
  const [search, setSearch] = useState('')
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')

  const summary = useQuery({
    queryKey: ['report-summary', orderId],
    enabled: !!orderId,
    queryFn: async () => (await api.get(`/reports/${orderId}/summary`)).data,
  })

  const rows = (reports.data || []) as any[]
  const selectedRow = rows.find((r: any) => r.order_id === orderId)
  const filteredRows = useMemo(() => {
    const q = search.trim().toLowerCase()
    if (!q) return rows
    return rows.filter((r: any) =>
      String(r.order_number || '').toLowerCase().includes(q) ||
      String(r.patient_name || '').toLowerCase().includes(q) ||
      String(r.patient_number || '').toLowerCase().includes(q)
    )
  }, [rows, search])

  const errMsg = (reason: unknown, fallback: string) =>
    (reason as { response?: { data?: { message?: string } } }).response?.data?.message || fallback

  const authorize = useMutation({
    mutationFn: async () => (await api.post(`/orders/${orderId}/report/authorize`)).data,
    onSuccess: () => {
      setError('')
      setMessage('Report authorization recorded. You can now preview, download, or print the report.')
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
      queryClient.invalidateQueries({ queryKey: ['report-summary', orderId] })
    },
    onError: (reason: unknown) => {
      setMessage('')
      setError(errMsg(reason, 'Unable to authorize report. Ensure every test result is authorized first.'))
    },
  })

  const openPdf = useMutation({
    mutationFn: async () => (await api.post(`/reports/${orderId}/generate?inline=true`, null, { responseType: 'blob' })).data,
    onSuccess: (blob: any) => {
      const url = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }))
      window.open(url, '_blank')
      setMessage('Authorized PDF report generated.')
      setError('')
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
      queryClient.invalidateQueries({ queryKey: ['report-summary', orderId] })
    },
    onError: (reason: unknown) => {
      setMessage('')
      setError(errMsg(reason, 'Unable to open PDF. Record report authorization first.'))
    },
  })

  const regeneratePdf = useMutation({
    mutationFn: async () => (await api.post(`/reports/${orderId}/generate?refresh=true`, null, { responseType: 'blob' })).data,
    onSuccess: (blob: any) => {
      const url = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }))
      const a = document.createElement('a')
      a.href = url
      a.download = `report-${orderId}.pdf`
      a.click()
      URL.revokeObjectURL(url)
      setError('')
      setMessage('PDF regenerated with the active template and downloaded.')
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
      queryClient.invalidateQueries({ queryKey: ['report-summary', orderId] })
    },
    onError: (reason: unknown) => {
      setMessage('')
      setError(errMsg(reason, 'Unable to regenerate PDF. Record report authorization first.'))
    },
  })
  const downloadPdf = useMutation({
    mutationFn: async () => (await api.post(`/reports/${orderId}/generate`, null, { responseType: 'blob' })).data,
    onSuccess: (blob: any) => {
      const url = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }))
      const link = document.createElement('a')
      link.href = url
      link.download = `report-${selectedRow?.order_number || 'labcare'}.pdf`
      document.body.appendChild(link)
      link.click()
      link.remove()
      URL.revokeObjectURL(url)
      setMessage('Authorized PDF report downloaded.')
      setError('')
      queryClient.invalidateQueries({ queryKey: ['reports-list'] })
      queryClient.invalidateQueries({ queryKey: ['report-summary', orderId] })
    },
    onError: (reason: unknown) => {
      setMessage('')
      setError(errMsg(reason, 'Unable to download PDF. Record report authorization first.'))
    },
  })

  const formatDate = (value: unknown) => {
    if (!value) return '-'
    const parsed = new Date(String(value))
    return Number.isNaN(parsed.getTime()) ? String(value) : parsed.toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' })
  }

  const calcAge = (dob: unknown) => {
    if (!dob) return '-'
    const birth = new Date(String(dob))
    if (Number.isNaN(birth.getTime())) return '-'
    const today = new Date()
    let years = today.getFullYear() - birth.getFullYear()
    const m = today.getMonth() - birth.getMonth()
    if (m < 0 || (m === 0 && today.getDate() < birth.getDate())) years--
    return years >= 0 ? `${years} yrs` : '-'
  }

  const formatRange = (p: any) => {
    if (p.textual_range) return String(p.textual_range)
    if (p.low_value !== null && p.low_value !== undefined && p.high_value !== null && p.high_value !== undefined) {
      return `${p.low_value} - ${p.high_value}`
    }
    if (p.low_value !== null && p.low_value !== undefined) return `>= ${p.low_value}`
    if (p.high_value !== null && p.high_value !== undefined) return `<= ${p.high_value}`
    return '-'
  }

  const detail = summary.data as any
  const orderMeta = detail?.order
  const reportMeta = detail?.report
  const reportParams = (detail?.parameters || []) as any[]
  const reportRemarks = (detail?.remarks || []) as any[]
  const allTestsAuthorized = selectedRow ? Number(selectedRow.total_tests) > 0 && Number(selectedRow.authorized_tests) === Number(selectedRow.total_tests) : false
  const isReportAuthorized = reportMeta?.status === 'AUTHORIZED' || selectedRow?.report_status === 'AUTHORIZED'

  return <Box>
    <Box className="no-print">
      <PageHeader title={mode === 'authorization' ? 'Report authorization' : 'Laboratory reports'} subtitle={mode === 'authorization' ? 'Review test orders and record final authorization' : 'Authorized A4 report preview, PDF download and printing'} />
      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {message && <Alert severity="success" sx={{ mb: 2 }}>{message}</Alert>}

      <Card variant="outlined" className="table-card mb-16"><CardContent>
        <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} gap={1.5} mb={2}>
          <Typography fontWeight={800}>Orders & report readiness</Typography>
          <TextField size="small" placeholder="Search order or patient..." value={search} onChange={(e) => setSearch(e.target.value)} sx={{ minWidth: 250 }} />
        </Stack>
        {reports.isLoading ? <Skeleton height={160} /> : filteredRows.length === 0 ? (
          <Typography variant="body2" color="text.secondary">No orders found.</Typography>
        ) : <Box sx={{ overflowX: 'auto' }}><Table size="small" className="enterprise-table"><TableHead><TableRow>
          <TableCell>Order</TableCell>
          <TableCell>Patient</TableCell>
          <TableCell>Tests authorized</TableCell>
          <TableCell>Report status</TableCell>
          <TableCell align="right">Action</TableCell>
        </TableRow></TableHead><TableBody>{filteredRows.map((row: any) => (
          <TableRow key={row.order_id} selected={row.order_id === orderId} hover onClick={() => { setOrderId(row.order_id); setError(''); setMessage('') }} sx={{ cursor: 'pointer' }}>
            <TableCell><Typography fontWeight={800} variant="body2">{row.order_number}</Typography></TableCell>
            <TableCell>{row.patient_name} <Typography component="span" variant="caption" color="text.secondary">({row.patient_number})</Typography></TableCell>
            <TableCell>{row.authorized_tests} / {row.total_tests}</TableCell>
            <TableCell><StatusChip value={row.report_status} /></TableCell>
            <TableCell align="right"><Button size="small" variant={row.order_id === orderId ? 'contained' : 'outlined'} onClick={() => { setOrderId(row.order_id); setError(''); setMessage('') }}>{row.order_id === orderId ? 'Selected' : 'Select'}</Button></TableCell>
          </TableRow>
        ))}</TableBody></Table></Box>}
      </CardContent></Card>

      <Card variant="outlined" className="panel-card mb-16"><CardContent><Stack spacing={2}>
        <TextField select size="small" label="Test order" value={orderId} onChange={(e) => { setOrderId(e.target.value); setError(''); setMessage('') }}>
          {rows.map((o: any) => <MenuItem key={o.order_id} value={o.order_id}>{o.order_number} · {o.patient_name} ({o.authorized_tests}/{o.total_tests} authorized · {o.report_status})</MenuItem>)}
        </TextField>
        {selectedRow && !allTestsAuthorized && <Alert severity="warning">
          {selectedRow.authorized_tests} of {selectedRow.total_tests} tests are authorized. Complete Result entry and authorization before releasing the final report.
        </Alert>}
        <Stack direction={{ xs: 'column', sm: 'row' }} gap={1} flexWrap="wrap">
          <Button variant="outlined" disabled={!orderId || !allTestsAuthorized || isReportAuthorized || authorize.isPending} onClick={() => authorize.mutate()} startIcon={<ShieldCheck size={17} />}>
            {isReportAuthorized ? 'Report authorized' : 'Record authorization'}
          </Button>
          <Button variant="contained" disabled={!orderId || !isReportAuthorized || openPdf.isPending} onClick={() => openPdf.mutate()} startIcon={<FileText size={17} />}>
            Generate and preview PDF
          </Button>
          <Button variant="outlined" disabled={!orderId || !isReportAuthorized || downloadPdf.isPending} onClick={() => downloadPdf.mutate()} startIcon={<ClipboardCheck size={17} />}>
            Download PDF
          </Button>
          <Button variant="outlined" disabled={!orderId || !isReportAuthorized || regeneratePdf.isPending} onClick={() => regeneratePdf.mutate()}>
            {regeneratePdf.isPending ? 'Regenerating...' : 'Regenerate PDF'}
          </Button>
          <Button variant="outlined" disabled={!orderId || !orderMeta} onClick={() => window.print()} startIcon={<Printer size={17} />}>
            Print report
          </Button>
        </Stack>
        {orderId && (
          <Box sx={{ mt: 2 }}>
            {inlinePdfLoading && <Typography variant="body2" color="text.secondary">Loading A4 PDF preview...</Typography>}
            {inlinePdfError && <Alert severity="error">{inlinePdfError}</Alert>}
            {inlinePdfUrl && (
              <Box
                component="iframe"
                title="Live A4 Report PDF Preview"
                src={inlinePdfUrl}
                sx={{ width: '100%', height: 860, border: '1px solid #dde5ed', borderRadius: 1, bgcolor: '#fff' }}
              />
            )}
          </Box>
        )}
      </Stack></CardContent></Card>
    </Box>

    {orderId && (summary.isLoading ? <Skeleton height={340} /> : orderMeta && <Box className="print-sheet" sx={!inlinePdfError ? { display: 'none', '@media print': { display: 'block' } } : undefined}>
      <Box sx={{ textAlign: 'center', mb: 2 }}>
        <Typography variant="h5" fontWeight={900} letterSpacing={0.4}>{orderMeta.report_header || orderMeta.laboratory_name || 'Diagnostic Laboratory'}</Typography>
        <Typography variant="caption" color="text.secondary" display="block">
          {[orderMeta.laboratory_address || orderMeta.branch_address, orderMeta.laboratory_phone || orderMeta.branch_phone ? `Phone: ${orderMeta.laboratory_phone || orderMeta.branch_phone}` : '', orderMeta.laboratory_email || orderMeta.branch_email ? `Email: ${orderMeta.laboratory_email || orderMeta.branch_email}` : '', orderMeta.registration_number ? `Reg. No.: ${orderMeta.registration_number}` : '', orderMeta.gstin ? `GSTIN: ${orderMeta.gstin}` : ''].filter(Boolean).join(' | ')}
        </Typography>
      </Box>

      <Box sx={{ bgcolor: previewAccent, color: '#fff', py: 1, px: 2, textAlign: 'center', fontWeight: 800, letterSpacing: 1, mb: 2 }}>
        DIAGNOSTIC REPORT {!isReportAuthorized ? '(DRAFT PREVIEW — NOT AUTHORIZED)' : ''}
      </Box>

      <Box className="print-meta-grid">
        <Box><Typography variant="caption" color="text.secondary">Patient</Typography><Typography variant="body2" fontWeight={800}>{orderMeta.patient_name || '-'}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Patient ID</Typography><Typography variant="body2">{orderMeta.patient_number || '-'}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Sex / Age</Typography><Typography variant="body2">{orderMeta.sex || '-'} / {calcAge(orderMeta.date_of_birth)}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Phone</Typography><Typography variant="body2">{orderMeta.patient_phone || '-'}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Referring doctor</Typography><Typography variant="body2">{orderMeta.doctor_name || '-'}{orderMeta.doctor_registration ? ` (${orderMeta.doctor_registration})` : ''}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Order no.</Typography><Typography variant="body2" fontWeight={800}>{orderMeta.order_number || '-'}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Sample / Specimen</Typography><Typography variant="body2">{orderMeta.sample_barcode || '-'}{orderMeta.specimen_type ? ` (${orderMeta.specimen_type})` : ''}</Typography></Box>
        <Box><Typography variant="caption" color="text.secondary">Collected / Received</Typography><Typography variant="body2">{formatDate(orderMeta.collected_at)} / {formatDate(orderMeta.received_at)}</Typography></Box>
      </Box>

      {Object.entries<any[]>(
        reportParams.reduce((acc: Record<string, any[]>, p: any) => {
          const key = p.test_name || 'Diagnostic Panel'
          if (!acc[key]) acc[key] = []
          acc[key].push(p)
          return acc
        }, {})
      ).map(([testName, params]) => (
        <Box key={testName} sx={{ mb: 2 }}>
          <Box sx={{ bgcolor: previewAccent, color: '#fff', px: 1.5, py: 0.6, fontWeight: 800, fontSize: '0.78rem', letterSpacing: 0.5, textTransform: 'uppercase' }}>
            {testName}
          </Box>
          <Table size="small" className="print-results-table">
            <TableHead><TableRow sx={{ '& th': { backgroundColor: `${previewTableHeader} !important`, color: '#fff !important' } }}>
              <TableCell>Investigation (Parameter)</TableCell>
              <TableCell>Result</TableCell>
              <TableCell>Unit</TableCell>
              <TableCell>Reference range</TableCell>
              <TableCell align="center">Flag</TableCell>
              <TableCell>Remark</TableCell>
            </TableRow></TableHead>
            <TableBody>{params.map((p: any, idx: number) => {
              const val = p.numeric_value !== null && p.numeric_value !== undefined ? String(p.numeric_value) : (p.textual_value || '-')
              const flag = String(p.flag || '-').toUpperCase()
              const flagClass = flag === 'HIGH' || flag === 'ABNORMAL' || flag === 'CRITICAL' ? 'print-flag-high' : flag === 'LOW' ? 'print-flag-low' : flag === 'NORMAL' ? 'print-flag-normal' : ''
              return <TableRow key={`${testName}-${p.parameter_name}-${idx}`}>
                <TableCell><Typography variant="body2" fontWeight={700}>{p.parameter_name}</Typography></TableCell>
                <TableCell><span className={flagClass} style={{ fontWeight: 700 }}>{val}</span></TableCell>
                <TableCell>{p.unit || '-'}</TableCell>
                <TableCell>{formatRange(p)}</TableCell>
                <TableCell align="center"><span className={flagClass}>{flag}</span></TableCell>
                <TableCell>{p.remark || '-'}</TableCell>
              </TableRow>
            })}</TableBody>
          </Table>
        </Box>
      ))}

      {reportRemarks.length > 0 && <Box sx={{ mt: 2, p: 1.5, bgcolor: '#f7fafc', border: '1px solid #dde5ed', borderRadius: 1 }}>
        <Typography variant="caption" fontWeight={800} display="block" mb={0.5}>CLINICAL REMARKS</Typography>
        {reportRemarks.map((r: any, idx: number) => <Typography key={idx} variant="body2"><strong>{r.test_name}:</strong> {r.professional_comment}</Typography>)}
      </Box>}

      <Typography variant="caption" color="text.secondary" display="block" textAlign="center" mt={3}>*** End of Report ***</Typography>

      <Stack direction="row" justifyContent="space-between" alignItems="flex-end" mt={4} pt={2} sx={{ borderTop: '1px solid #dde5ed' }}>
        <Box>
          <Typography variant="caption" color="text.secondary" display="block">Branch: {orderMeta.branch_name || '-'}</Typography>
          {reportMeta?.verification_code && <Typography variant="caption" color="text.secondary" display="block">Verification: {reportMeta.verification_code}</Typography>}
        </Box>
        <Box sx={{ textAlign: 'right' }}>
          <Typography variant="body2" fontWeight={800}>{orderMeta.report_signatory || 'Authorized laboratory professional'}</Typography>
          <Typography variant="caption" color="text.secondary" display="block">Authorized on: {formatDate(reportMeta?.authorized_at)}</Typography>
        </Box>
      </Stack>

      {orderMeta.report_footer && <Typography variant="caption" color="text.secondary" display="block" textAlign="center" mt={2}>{orderMeta.report_footer}</Typography>}
    </Box>)}
  </Box>
}
function InventoryPage() {
  return <DataWorkspace title="Inventory" subtitle="Stock items, reorder levels and laboratory supplies" endpoint="/inventory/items" searchable createLabel="Add inventory item" emptyDescription="No inventory items are configured. Add supplies to track stock and reorder levels." createFields={[
    {name:'sku',label:'SKU'}, {name:'name',label:'Item name'}, {name:'unit',label:'Unit'}, {name:'reorderLevel',label:'Reorder level',type:'number'}
  ]} columns={[{key:'sku',label:'SKU'},{key:'name',label:'Item'},{key:'unit',label:'Unit'},{key:'reorder_level',label:'Reorder level'}]} />
}

function AdministrationPage() {
  const queryClient=useQueryClient()
  const branches=useQuery({queryKey:['administration-branches'],queryFn:async()=> (await api.get('/administration/branches')).data})
  const staff=useQuery({queryKey:['administration-staff'],queryFn:async()=> (await api.get('/administration/staff')).data})
  const [staffOpen,setStaffOpen]=useState(false)
  const [fullName,setFullName]=useState('')
  const [email,setEmail]=useState('')
  const [password,setPassword]=useState('')
  const [role,setRole]=useState('Receptionist')
  const [branchId,setBranchId]=useState('')
  const create=useMutation({mutationFn:async()=> (await api.post('/administration/staff',{fullName,email,password,role,branchId:branchId||null})).data,onSuccess:()=>{queryClient.invalidateQueries({queryKey:['administration-staff']});setStaffOpen(false)}})
  const disable=useMutation({mutationFn:async(id:string)=> (await api.patch(`/administration/staff/${id}/disable`)).data,onSuccess:()=>queryClient.invalidateQueries({queryKey:['administration-staff']})})
  return <Box><PageHeader title="Staff and branches" subtitle="Branch locations and staff access" action={<Button variant="contained" startIcon={<UserCog size={17}/>} onClick={()=>setStaffOpen(true)}>Add staff account</Button>}/>
    <Box className="dashboard-grid mb-16">
      <Card variant="outlined" className="panel-card"><CardContent><Typography fontWeight={800}>Branches</Typography>{((branches.data||[]) as any[]).length===0?<Typography variant="body2" color="text.secondary" mt={2}>No branches configured.</Typography>:((branches.data||[]) as any[]).map(b=><Stack key={b.id} direction="row" justifyContent="space-between" py={1}><Typography variant="body2" fontWeight={750}>{b.name}</Typography><StatusChip value={b.active?'ACTIVE':'INACTIVE'}/></Stack>)}</CardContent></Card>
      <Card variant="outlined" className="panel-card" sx={{gridColumn:'span 2'}}><CardContent><Typography fontWeight={800}>Staff accounts</Typography>{((staff.data||[]) as any[]).length===0?<Typography variant="body2" color="text.secondary" mt={2}>No staff accounts are configured.</Typography>:<Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Name</TableCell><TableCell>Email</TableCell><TableCell>Role</TableCell><TableCell>Status</TableCell><TableCell align="right">Action</TableCell></TableRow></TableHead><TableBody>{((staff.data||[]) as any[]).map(s=><TableRow key={s.id}><TableCell>{s.full_name}</TableCell><TableCell>{s.email}</TableCell><TableCell>{s.role}</TableCell><TableCell><StatusChip value={s.active?'ACTIVE':'DISABLED'}/></TableCell><TableCell align="right">{s.active&&<Button size="small" color="error" onClick={()=>disable.mutate(s.id)}>Disable</Button>}</TableCell></TableRow>)}</TableBody></Table>}</CardContent></Card>
    </Box>
    <Dialog open={staffOpen} onClose={()=>setStaffOpen(false)} fullWidth maxWidth="sm"><DialogTitle>Add staff account</DialogTitle><DialogContent><Stack spacing={2} pt={1}>
      <TextField size="small" label="Full name" value={fullName} onChange={e=>setFullName(e.target.value)}/>
      <TextField size="small" label="Email" type="email" value={email} onChange={e=>setEmail(e.target.value)}/>
      <TextField size="small" label="Temporary password" type="password" value={password} onChange={e=>setPassword(e.target.value)}/>
      <TextField select size="small" label="Role" value={role} onChange={e=>setRole(e.target.value)}>{['Receptionist','Billing Executive','Phlebotomist','Laboratory Technician','Pathologist','Report Approver','Laboratory Administrator','Branch Manager'].map(r=><MenuItem key={r} value={r}>{r}</MenuItem>)}</TextField>
      <TextField select size="small" label="Branch" value={branchId} onChange={e=>setBranchId(e.target.value)}>{((branches.data||[]) as any[]).map(b=><MenuItem key={b.id} value={b.id}>{b.name}</MenuItem>)}</TextField>
    </Stack></DialogContent><DialogActions><Button onClick={()=>setStaffOpen(false)}>Cancel</Button><Button variant="contained" disabled={!fullName||!email||!password||create.isPending} onClick={()=>create.mutate()}>Create account</Button></DialogActions></Dialog>
  </Box>
}

function FinancialReportsPage() {
  const report=useQuery({queryKey:['financial-reports'],queryFn:async()=> (await api.get('/invoices/financial-reports')).data})
  const d=report.data||{} as any
  return <Box><PageHeader title="Financial reports" subtitle="Collections and refund summary" action={<Button variant="outlined" startIcon={<Printer size={17}/>} onClick={()=>window.print()}>Print report</Button>}/>
    {report.isLoading?<Skeleton height={180}/>:report.isError?<Alert severity="error">Unable to load financial reports.</Alert>:<>
      <Box className="metric-grid mb-16">
        <MetricCard title="Total billed" value={money(d.totalBilled)} icon={<ReceiptIndianRupee size={20}/>} tone="blue"/>
        <MetricCard title="Collected" value={money(d.collected)} icon={<CircleDollarSign size={20}/>} tone="green"/>
        <MetricCard title="Refunds" value={money(d.refunds)} icon={<CreditCard size={20}/>} tone="amber"/>
      </Box>
      <Card variant="outlined" className="panel-card"><CardContent><Typography fontWeight={800}>Daily collections - last 30 days</Typography>
        {(d.dailyCollections||[]).length===0?<Typography variant="body2" color="text.secondary" mt={2}>No collections recorded in the last 30 days.</Typography>:<Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Date</TableCell><TableCell align="right">Collected</TableCell></TableRow></TableHead><TableBody>{d.dailyCollections.map((r:any)=><TableRow key={r.date}><TableCell>{r.date}</TableCell><TableCell align="right">{money(r.amount)}</TableCell></TableRow>)}</TableBody></Table>}
      </CardContent></Card>
    </>}
  </Box>
}

function AuditPage() {
  const logs=useQuery({queryKey:['audit-logs'],queryFn:async()=> (await api.get('/administration/audit-logs')).data})
  return <Box><PageHeader title="Audit logs" subtitle="Security and operational activity"/>
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {logs.isLoading?<Skeleton height={180}/>:logs.isError?<Alert sx={{m:2}} severity="error">Unable to load audit logs.</Alert>:((logs.data||[]) as any[]).length===0?<EmptyState icon={<ClipboardList size={24}/>} title="No audit events" description="Security-sensitive actions will appear here after they are recorded."/>:<Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Action</TableCell><TableCell>Entity</TableCell><TableCell>Time</TableCell></TableRow></TableHead><TableBody>{((logs.data||[]) as any[]).map(r=><TableRow key={r.id}><TableCell>{r.action}</TableCell><TableCell>{r.entity_type||'-'} {r.entity_id?`· ${r.entity_id}`:''}</TableCell><TableCell>{r.created_at?new Date(r.created_at).toLocaleString('en-IN'):'-'}</TableCell></TableRow>)}</TableBody></Table>}
    </CardContent></Card>
  </Box>
}

function SettingsPage() {
  const settings=useQuery({queryKey:['laboratory-settings'],queryFn:async()=> (await api.get('/administration/settings')).data})
  const [form,setForm]=useState<Record<string,string>>({})
  const [notice,setNotice]=useState('')
  const save=useMutation({mutationFn:async()=> (await api.put('/administration/settings',{
    timeZone: form.timeZone ?? settings.data?.time_zone ?? 'Asia/Kolkata',
    currency: form.currency ?? settings.data?.currency ?? 'INR',
    invoicePrefix: form.invoicePrefix ?? settings.data?.invoice_prefix ?? 'INV',
    orderPrefix: form.orderPrefix ?? settings.data?.order_prefix ?? 'ORD',
    laboratoryName: form.laboratoryName ?? settings.data?.laboratory_name ?? 'Volna Laboratory',
    address: form.address ?? settings.data?.address ?? '',
    phone: form.phone ?? settings.data?.phone ?? '',
    email: form.email ?? settings.data?.email ?? '',
    registrationNumber: form.registrationNumber ?? settings.data?.registration_number ?? '',
    gstin: form.gstin ?? settings.data?.gstin ?? '',
    reportHeader: form.reportHeader ?? settings.data?.report_header ?? '',
    reportFooter: form.reportFooter ?? settings.data?.report_footer ?? '',
    reportSignatory: form.reportSignatory ?? settings.data?.report_signatory ?? '',
    reportLogoUrl: form.reportLogoUrl ?? settings.data?.report_logo_url ?? ''
  })).data,onSuccess:()=>setNotice('Laboratory settings updated.')})
  return <Box><PageHeader title="Laboratory settings" subtitle="Tenant and document configuration"/>
    {notice&&<Alert severity="success" sx={{mb:2}}>{notice}</Alert>}
    {settings.isLoading?<Skeleton height={300}/>:settings.isError?<Alert severity="error">Unable to load laboratory settings.</Alert>:<Card variant="outlined" className="panel-card"><CardContent><Stack spacing={2}>
      <Typography variant="subtitle2" fontWeight={800}>Laboratory identity</Typography>
      <TextField size="small" label="Laboratory name" value={form.laboratoryName ?? settings.data?.laboratory_name ?? ''} onChange={e=>setForm({...form,laboratoryName:e.target.value})}/>
      <TextField size="small" label="Address" multiline minRows={2} value={form.address ?? settings.data?.address ?? ''} onChange={e=>setForm({...form,address:e.target.value})}/>
      <Stack direction={{xs:'column',sm:'row'}} gap={2}>
        <TextField fullWidth size="small" label="Phone number" value={form.phone ?? settings.data?.phone ?? ''} onChange={e=>setForm({...form,phone:e.target.value})}/>
        <TextField fullWidth size="small" label="Email address" type="email" value={form.email ?? settings.data?.email ?? ''} onChange={e=>setForm({...form,email:e.target.value})}/>
      </Stack>
      <Stack direction={{xs:'column',sm:'row'}} gap={2}>
        <TextField fullWidth size="small" label="Registration number" value={form.registrationNumber ?? settings.data?.registration_number ?? ''} onChange={e=>setForm({...form,registrationNumber:e.target.value})}/>
        <TextField fullWidth size="small" label="GSTIN" value={form.gstin ?? settings.data?.gstin ?? ''} onChange={e=>setForm({...form,gstin:e.target.value})}/>
      </Stack>
      <Divider/>
      <Typography variant="subtitle2" fontWeight={800}>Document configuration</Typography>
      <TextField size="small" label="Time zone" value={form.timeZone ?? settings.data?.time_zone ?? 'Asia/Kolkata'} onChange={e=>setForm({...form,timeZone:e.target.value})}/>
      <TextField size="small" label="Currency" value={form.currency ?? settings.data?.currency ?? 'INR'} onChange={e=>setForm({...form,currency:e.target.value})}/>
      <TextField size="small" label="Invoice prefix" value={form.invoicePrefix ?? settings.data?.invoice_prefix ?? 'INV'} onChange={e=>setForm({...form,invoicePrefix:e.target.value})}/>
      <TextField size="small" label="Order prefix" value={form.orderPrefix ?? settings.data?.order_prefix ?? 'ORD'} onChange={e=>setForm({...form,orderPrefix:e.target.value})}/>
      <TextField size="small" label="Report header" value={form.reportHeader ?? settings.data?.report_header ?? ''} onChange={e=>setForm({...form,reportHeader:e.target.value})} placeholder="Displayed at the top of diagnostic reports"/>
      <TextField size="small" label="Report logo URL" value={form.reportLogoUrl ?? settings.data?.report_logo_url ?? ''} onChange={e=>setForm({...form,reportLogoUrl:e.target.value})} placeholder="Optional public HTTPS image URL"/>
      <TextField size="small" label="Report footer" multiline minRows={3} value={form.reportFooter ?? settings.data?.report_footer ?? ''} onChange={e=>setForm({...form,reportFooter:e.target.value})}/>
      <TextField size="small" label="Authorized signatory text" value={form.reportSignatory ?? settings.data?.report_signatory ?? ''} onChange={e=>setForm({...form,reportSignatory:e.target.value})} placeholder="Dr. Name, Qualification"/>
      <Button variant="contained" sx={{alignSelf:'flex-start'}} disabled={save.isPending} onClick={()=>save.mutate()}>{save.isPending?'Saving...':'Save settings'}</Button>
    </Stack></CardContent></Card>}
  </Box>
}

function BackupPage() {
  return <Box><PageHeader title="Backup and restore" subtitle="Local PostgreSQL operational status"/>
    <Card variant="outlined" className="panel-card"><CardContent><Stack direction="row" gap={2} alignItems="flex-start"><Box className="empty-icon"><DatabaseBackup size={24}/></Box><Box><Typography fontWeight={800}>Database backup operations</Typography><Typography variant="body2" color="text.secondary" mt={0.5}>A PostgreSQL backup script is available in the repository. Automated status, encrypted off-site storage and restoration approval are environment operations and are not simulated in the UI.</Typography><Chip size="small" label="Script-backed" sx={{mt:2}}/></Box></Stack></CardContent></Card>
  </Box>
}

function SubscriptionPage() {
  return <SubscriptionWorkspace />
}

function NotificationsPage() {
  return <DataWorkspace title="Notifications" subtitle="Queued laboratory notifications" endpoint="/notifications" emptyDescription="No notifications have been queued." createLabel="Queue notification" createFields={[
    {name:'recipient',label:'Recipient'}, {name:'channel',label:'Channel'}, {name:'template',label:'Template'}, {name:'payloadJson',label:'Payload JSON'}
  ]} columns={[{key:'recipient',label:'Recipient'},{key:'channel',label:'Channel'},{key:'template',label:'Template'},{key:'status',label:'Status',format:v=><StatusChip value={v}/>}]}/>
}

function BillingPage() {
  const queryClient=useQueryClient()
  const invoices=useQuery({queryKey:['invoices'],queryFn:async()=> (await api.get('/invoices')).data})
  const [invoice,setInvoice]=useState<any|null>(null)
  const [amount,setAmount]=useState('')
  const [method,setMethod]=useState('CASH')
  const [reference,setReference]=useState('')
  const [error,setError]=useState('')
  const pay=useMutation({mutationFn:async()=> (await api.post(`/invoices/${invoice.id}/payments`,{amount:Number(amount),method,reference})).data,onSuccess:()=>{queryClient.invalidateQueries({queryKey:['invoices']});queryClient.invalidateQueries({queryKey:['dashboard']});setInvoice(null);setAmount('')},onError:(reason:unknown)=>setError((reason as {response?:{data?:{message?:string}}}).response?.data?.message||'Unable to collect payment')})
  const rows=(invoices.data||[]) as any[]
  const total=rows.reduce((sum,r)=>sum+Number(r.total||0),0)
  const collected=rows.reduce((sum,r)=>sum+Number(r.paid_amount||0),0)
  const outstanding=rows.reduce((sum,r)=>sum+Math.max(0,Number(r.total||0)-Number(r.paid_amount||0)),0)
  return <Box>
    <PageHeader title="Billing" subtitle="Invoices, payment collection and outstanding balances" action={<Button variant="contained" startIcon={<Printer size={17}/>} onClick={()=>window.print()}>Print daily report</Button>}/>
    <Box className="metric-grid mb-16">
      <MetricCard title="Total billed" value={money(total)} icon={<ReceiptIndianRupee size={20}/>} tone="blue"/>
      <MetricCard title="Collected" value={money(collected)} icon={<CircleDollarSign size={20}/>} tone="green"/>
      <MetricCard title="Outstanding" value={money(outstanding)} icon={<CreditCard size={20}/>} tone="amber"/>
      <MetricCard title="Invoices" value={rows.length} icon={<FileText size={20}/>} tone="teal"/>
    </Box>
    {error&&<Alert severity="error" sx={{mb:2}}>{error}</Alert>}
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {invoices.isLoading?<Box p={2}>{[1,2,3].map(i=><Skeleton key={i} height={52}/>)}</Box>:rows.length===0?<EmptyState icon={<ReceiptIndianRupee size={24}/>} title="No invoices" description="Invoices are created automatically when a test order is generated."/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Invoice</TableCell><TableCell>Patient</TableCell><TableCell>Order</TableCell><TableCell>Total</TableCell><TableCell>Collected</TableCell><TableCell>Status</TableCell><TableCell align="right">Action</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell><Typography variant="body2" fontWeight={750}>{row.invoice_number}</Typography></TableCell><TableCell>{row.patient_name}</TableCell><TableCell>{row.order_number}</TableCell><TableCell>{money(row.total)}</TableCell><TableCell>{money(row.paid_amount)}</TableCell><TableCell><StatusChip value={row.status}/></TableCell><TableCell align="right">{!['PAID','CANCELLED'].includes(row.status)&&<Button size="small" onClick={()=>{setInvoice(row);setAmount(String(Math.max(0,Number(row.total)-Number(row.paid_amount))))}}>Collect</Button>}</TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
    <Dialog open={!!invoice} onClose={()=>setInvoice(null)} fullWidth maxWidth="sm"><DialogTitle>Collect payment</DialogTitle><DialogContent><Stack spacing={2} pt={1}>
      {invoice&&<Alert severity="info">{invoice.invoice_number} · Outstanding {money(Number(invoice.total)-Number(invoice.paid_amount))}</Alert>}
      <TextField size="small" label="Amount" type="number" value={amount} onChange={e=>setAmount(e.target.value)} />
      <TextField select size="small" label="Payment method" value={method} onChange={e=>setMethod(e.target.value)}><MenuItem value="CASH">Cash</MenuItem><MenuItem value="UPI">UPI</MenuItem><MenuItem value="CARD">Card</MenuItem><MenuItem value="BANK_TRANSFER">Bank transfer</MenuItem></TextField>
      <TextField size="small" label="Reference" value={reference} onChange={e=>setReference(e.target.value)} />
    </Stack></DialogContent><DialogActions><Button onClick={()=>setInvoice(null)}>Cancel</Button><Button variant="contained" disabled={!amount||pay.isPending} onClick={()=>pay.mutate()}>{pay.isPending?'Recording...':'Record payment'}</Button></DialogActions></Dialog>
  </Box>
}

function PaymentsPage() {
  return <BillingPage/>
}

function SamplesPage() {
  const queryClient=useQueryClient()
  const samples=useQuery({queryKey:['samples'],queryFn:async()=> (await api.get('/samples')).data})
  const [error,setError]=useState('')
  const collect=useMutation({mutationFn:async(id:string)=> (await api.patch(`/samples/${id}/collect`)).data,onSuccess:()=>queryClient.invalidateQueries({queryKey:['samples']}),onError:()=>setError('Unable to update collection status')})
  const receive=useMutation({mutationFn:async(id:string)=> (await api.patch(`/samples/${id}/receive`)).data,onSuccess:()=>queryClient.invalidateQueries({queryKey:['samples']}),onError:()=>setError('Unable to update receipt status')})
  const rows=(samples.data||[]) as any[]
  return <Box><PageHeader title="Sample collection" subtitle="Barcodes, collection and laboratory receipt" action={<Button variant="outlined" startIcon={<Printer size={17}/>} onClick={()=>window.print()}>Print barcode labels</Button>}/>
    {error&&<Alert severity="error" sx={{mb:2}}>{error}</Alert>}
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {samples.isLoading?<Box p={2}>{[1,2,3].map(i=><Skeleton key={i} height={52}/>)}</Box>:rows.length===0?<EmptyState icon={<ScanBarcode size={24}/>} title="No samples awaiting collection" description="Generate a sample from a test order to start the laboratory workflow."/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Barcode</TableCell><TableCell>Order</TableCell><TableCell>Specimen</TableCell><TableCell>Status</TableCell><TableCell align="right">Actions</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell><Typography variant="body2" fontWeight={800}>{row.barcode}</Typography></TableCell><TableCell>{row.order_number}</TableCell><TableCell>{row.specimen_type}</TableCell><TableCell><StatusChip value={row.status}/></TableCell><TableCell align="right"><Stack direction="row" justifyContent="flex-end">{row.status==='AWAITING_COLLECTION'&&<Button size="small" onClick={()=>collect.mutate(row.id)}>Mark collected</Button>} {row.status==='COLLECTED'&&<Button size="small" onClick={()=>receive.mutate(row.id)}>Receive in lab</Button>}</Stack></TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
  </Box>
}

function AppointmentsPage() {
  const queryClient=useQueryClient()
  const appointments=useQuery({queryKey:['appointments'],queryFn:async()=> (await api.get('/appointments')).data})
  const patients=useQuery({queryKey:['patients'],queryFn:async()=> (await api.get('/patients')).data})
  const [open,setOpen]=useState(false)
  const [patientId,setPatientId]=useState('')
  const [appointmentAt,setAppointmentAt]=useState('')
  const [type,setType]=useState('Collection')
  const create=useMutation({mutationFn:async()=> (await api.post('/appointments',{patientId,appointmentAt:new Date(appointmentAt).toISOString(),type})).data,onSuccess:()=>{queryClient.invalidateQueries({queryKey:['appointments']});queryClient.invalidateQueries({queryKey:['dashboard']});setOpen(false)}})
  const cancel=useMutation({mutationFn:async(id:string)=> (await api.patch(`/appointments/${id}/cancel`)).data,onSuccess:()=>queryClient.invalidateQueries({queryKey:['appointments']})})
  const rows=(appointments.data||[]) as any[]
  return <Box><PageHeader title="Appointments" subtitle="Patient visits and home collections" action={<Button variant="contained" startIcon={<Plus size={17}/>} onClick={()=>setOpen(true)}>Schedule appointment</Button>}/>
    <Card variant="outlined" className="table-card"><CardContent sx={{p:'0 !important'}}>
      {appointments.isLoading?<Box p={2}><Skeleton height={52}/></Box>:rows.length===0?<EmptyState icon={<CalendarDays size={24}/>} title="No appointments scheduled" description="Schedule the first patient visit or home collection." action={<Button variant="contained" onClick={()=>setOpen(true)}>Schedule appointment</Button>}/>:<Box sx={{overflowX:'auto'}}><Table size="small" className="enterprise-table"><TableHead><TableRow><TableCell>Patient</TableCell><TableCell>Date and time</TableCell><TableCell>Type</TableCell><TableCell>Status</TableCell><TableCell align="right">Action</TableCell></TableRow></TableHead><TableBody>{rows.map(row=><TableRow key={row.id}><TableCell>{row.patient_name}</TableCell><TableCell>{new Date(row.appointment_at).toLocaleString('en-IN')}</TableCell><TableCell>{row.type}</TableCell><TableCell><StatusChip value={row.status}/></TableCell><TableCell align="right">{row.status==='SCHEDULED'&&<Button size="small" color="error" onClick={()=>cancel.mutate(row.id)}>Cancel</Button>}</TableCell></TableRow>)}</TableBody></Table></Box>}
    </CardContent></Card>
    <Dialog open={open} onClose={()=>setOpen(false)} fullWidth maxWidth="sm"><DialogTitle>Schedule appointment</DialogTitle><DialogContent><Stack spacing={2} pt={1}>
      <TextField select size="small" label="Patient" value={patientId} onChange={e=>setPatientId(e.target.value)}>{((patients.data||[]) as any[]).map(p=><MenuItem key={p.id} value={p.id}>{p.patient_number} - {p.full_name}</MenuItem>)}</TextField>
      <TextField size="small" label="Date and time" type="datetime-local" value={appointmentAt} onChange={e=>setAppointmentAt(e.target.value)} InputLabelProps={{shrink:true}}/>
      <TextField select size="small" label="Visit type" value={type} onChange={e=>setType(e.target.value)}><MenuItem value="Collection">Sample collection</MenuItem><MenuItem value="Home Collection">Home collection</MenuItem><MenuItem value="Consultation">Consultation</MenuItem></TextField>
    </Stack></DialogContent><DialogActions><Button onClick={()=>setOpen(false)}>Cancel</Button><Button variant="contained" disabled={!patientId||!appointmentAt||create.isPending} onClick={()=>create.mutate()}>Schedule</Button></DialogActions></Dialog>
  </Box>
}
