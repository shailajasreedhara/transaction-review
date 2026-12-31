import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import './style.css'

type Outcome = 'CLEARED' | 'ESCALATED'
type Status = 'OPEN' | Outcome
type Case = {
  id: number; merchant: string; cents: number; signal: string; evidence: string
  status: Status; reason: string | null; decidedAt: string | null; recordedAt: string | null
}

const money = new Intl.NumberFormat('en-US', {style: 'currency', currency: 'USD'})
const labels = { OPEN: 'Open', ESCALATED: 'Escalated', CLEARED: 'Cleared' }
const filters = ['All', 'OPEN', 'ESCALATED', 'CLEARED'] as const
const time = (value: string) => new Date(value).toLocaleString()

function App() {
  const [rows, setRows] = useState<Case[]>([])
  const [filter, setFilter] = useState<typeof filters[number]>('All')
  const [id, select] = useState<number>()
  const [query, search] = useState('')
  const [message, notify] = useState('')
  const [offline, setOffline] = useState(false)
  const [busy, setBusy] = useState(false)
  const [generation, reload] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    let timer: number
    async function refresh() {
      try {
        const result = await fetch('/api/cases', {signal: controller.signal})
        if (!result.ok) throw Error()
        const data: Case[] = await result.json()
        if (!controller.signal.aborted) {
          setRows(data)
          setOffline(false)
        }
      } catch {
        if (!controller.signal.aborted) setOffline(true)
      } finally {
        if (!controller.signal.aborted) timer = window.setTimeout(refresh, 4000)
      }
    }
    refresh()
    return () => {controller.abort(); clearTimeout(timer)}
  }, [generation])

  const visible = rows.filter(r => (filter === 'All' || filter === r.status) &&
    [r.merchant, String(r.id), r.signal].join(' ').toLowerCase().includes(query.trim().toLowerCase()))
  const item = visible.find(r => r.id === id) ?? visible[0]

  async function decide(caseId: number, outcome: Outcome, reason: string) {
    setBusy(true)
    try {
      const result = await fetch('/api/cases/' + caseId + '/decision', {
        method: 'POST', headers: {'Content-Type':'application/json'},
        body: JSON.stringify({outcome, reason})
      })
      if (result.status === 409) notify('Another reviewer already decided case #' + caseId + '.')
      else if (result.ok) notify('Case #' + caseId + ' ' + labels[outcome].toLowerCase() + '.')
      else notify('Decision rejected. Check the case and reason.')
    } catch {
      notify('Connection lost. Check case status before trying again.')
    } finally {
      reload(n => n + 1)
      setBusy(false)
    }
  }

  return <>
    <header><div><b><i>≋</i> Ledger</b><span>Operations</span><small>Demo data</small></div></header>
    <main>
      <h1>Transaction review</h1>
      <p>Investigate flagged purchases and record a decision.</p>
      <nav aria-label="Case status">{filters.map(f =>
        <button key={f} aria-pressed={filter === f} onClick={() => setFilter(f)}>
          {f === 'All' ? 'All cases' : labels[f]} <strong>{rows.filter(r => f === 'All' || r.status === f).length}</strong>
        </button>)}</nav>
      <div role="status">{offline ? 'Queue unavailable. Retrying…' : message}</div>
      <section>
        <article>
          <input type="search" aria-label="Search cases" placeholder="Search merchant, case ID or signal" value={query} onChange={e => search(e.target.value)}/>
          {visible.map(r => <button className="row" key={r.id} aria-pressed={r.id === item?.id}
            onClick={() => {select(r.id); notify('')}}>
            <span><b>{r.merchant}</b><small>#{r.id} · {r.signal}</small></span>
            <span><b>{money.format(r.cents / 100)}</b><small className={r.status}>{labels[r.status]}</small></span>
          </button>)}
          {!visible.length && <p>{rows.length ? 'No matching cases.' : 'Loading cases…'}</p>}
        </article>
        {item && <Details key={item.id} item={item} disabled={offline || busy} decide={decide}/>}
      </section>
    </main>
  </>
}

function Details({item, disabled, decide}: {
  item: Case; disabled: boolean; decide: (id: number, outcome: Outcome, reason: string) => void
}) {
  const [reason, edit] = useState('')
  const blocked = disabled || reason.trim().length < 5
  return <aside>
    <small>CASE #{item.id} · {labels[item.status].toUpperCase()}</small>
    <h2>{item.merchant}</h2>
    <div className="amount">{money.format(item.cents / 100)}</div>
    <div className="signal"><b>{item.signal}</b><p>{item.evidence}</p></div>
    {item.status === 'OPEN' ? <>
      <label htmlFor="reason">Decision reason</label>
      <textarea id="reason" value={reason} maxLength={240} onChange={e => edit(e.target.value)}
        placeholder="What did you verify?"/>
      <small>5–240 characters · Use synthetic details only</small>
      <footer>
        <button disabled={blocked} onClick={() => decide(item.id,'CLEARED',reason)}>Clear case</button>
        <button disabled={blocked} onClick={() => decide(item.id,'ESCALATED',reason)}>Escalate</button>
      </footer>
    </> : <>
      <b>Decision reason</b><p>{item.reason}</p>
      <hr/><b>Audit history</b>
      {item.decidedAt && <p>Decision saved · {time(item.decidedAt)}</p>}
      <p>{item.recordedAt ? 'Audit recorded · ' + time(item.recordedAt) : 'Audit pending'}</p>
    </>}
  </aside>
}
createRoot(document.getElementById('root')!).render(<App/>)
