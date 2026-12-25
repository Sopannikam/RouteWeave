import React, { useEffect, useState, useRef } from 'react'
import { createRoot } from 'react-dom/client'
import './style.css'

type Leg = { bus:string; seat:number; start:number; end:number; from:string; to:string; departure:string; arrival:string; fare:number }
type Journey = {type:'DIRECT'|'SEAT_CHANGE'|'TRANSFER'; legs:Leg[]; fare:number; arrival:string}
type Booking = {id:string; state:'HELD'|'CONFIRMED'|'EXPIRED'; expiresAt:string|null; itinerary:Journey}
type Auth = {token:string; email:string; expiresAt:string; refreshToken:string}
type Source = {id:string; operator:string; version:string; section:string; content:string; documentId?:string; page?:number}
type PolicyJob = {id:string;filename:string;state:'QUEUED'|'RUNNING'|'READY'|'FAILED';attempts:number;chunks:number;error:string|null}
function accountRole(token:string):string {try {return JSON.parse(atob(token.split('.')[1].replace(/-/g,'+').replace(/_/g,'/'))).role||'USER'}catch{return 'USER'}}
type Reply = {answer:string; mode:string; sources:Source[]; routes:Journey[]}
const money=(n:number)=> new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR',maximumFractionDigits:0}).format(n)
const time=(value:string)=>value.slice(0,5)
const title=(j:Journey)=>j.type==='DIRECT'?'Stay in one seat':j.type==='SEAT_CHANGE'?'Change seats, stay on the bus':'Change buses'
async function api<T>(path:string, body?:unknown, token?:string,extraHeaders:Record<string,string>={}):Promise<T> {
  const response=await fetch('/api'+path,{
    method:body===undefined?'GET':'POST',
    headers:{...(body===undefined?{}:{'Content-Type':'application/json'}),...(token?{Authorization:'Bearer '+token}:{}),...extraHeaders},
    ...(body===undefined?{}:{body:JSON.stringify(body)})
  })
  if (!response.ok) {
    let message='Request failed ('+response.status+')'
    try { const data=await response.json(); message=data.message||message } catch {}
    if (response.status===401) message='Please sign in and try again.'
    throw new Error(message)
  }
  return response.json() as Promise<T>
}
function RouteCard({route,disabled,hold}:{route:Journey;disabled:boolean;hold:()=>void}) {
  return <article className="route-card">
    <div className="card-top"><div><span className="tag">{title(route)}</span><h3>{route.legs[0].from} → {route.legs.at(-1)?.to}</h3></div><strong className="price">{money(route.fare)}</strong></div>
    <div className="legs">{route.legs.map((l,i)=><React.Fragment key={l.bus+':'+l.seat+':'+l.start}>
      {i>0&&<div className="connection">{route.type==='TRANSFER'?'Switch buses':'Move to seat '+l.seat} at {l.from}</div>}
      <div className="leg"><div><strong>{time(l.departure)}</strong><span>{l.from}</span></div><div className="track"><span>{l.bus} · Seat {l.seat}</span><i/></div><div className="right"><strong>{time(l.arrival)}</strong><span>{l.to}</span></div></div>
    </React.Fragment>)}</div>
    <button className="primary" disabled={disabled} onClick={hold}>Hold itinerary · 5 min</button>
  </article>
}
function App(){
  const [cities,setCities]=useState<string[]>(['Sambhajinagar','Ahilyanagar','Pune','Nagpur'])
  const [from,setFrom]=useState('Sambhajinagar'),[to,setTo]=useState('Pune')
  const [routes,setRoutes]=useState<Journey[]>([]),[searched,setSearched]=useState(false)
  const [auth,setAuth]=useState<Auth|null>(null),[email,setEmail]=useState(''),[password,setPassword]=useState('')
  const [booking,setBooking]=useState<Booking|null>(null),[now,setNow]=useState(Date.now())
  const [pending,setPending]=useState<Journey|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState('')
  const [question,setQuestion]=useState('Can I take luggage from Sambhajinagar to Pune?')
  const [reply,setReply]=useState<Reply|null>(null),[asking,setAsking]=useState(false),[askError,setAskError]=useState('')
  const activeStream=useRef<AbortController|null>(null)
  const holdKey=useRef<{signature:string,key:string}|null>(null)
  const [policyFile,setPolicyFile]=useState<File|null>(null),[policyJob,setPolicyJob]=useState<PolicyJob|null>(null),[policyError,setPolicyError]=useState(''),[uploading,setUploading]=useState(false)
  const [ticket,setTicket]=useState<{bookingId:string,issuedAt:string}|null>(null)
  useEffect(()=>{api<string[]>('/cities').then(setCities).catch(e=>setError(e.message))},[])
  useEffect(()=>{const timer=window.setInterval(()=>setNow(Date.now()),1000);return ()=>window.clearInterval(timer)},[])
  async function search(origin=from,destination=to){
    setBusy(true);setError('');setSearched(true);setRoutes([])
    try{setRoutes(await api<Journey[]>('/routes?'+new URLSearchParams({from:origin,to:destination})))}catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  async function login(register:boolean){
    setBusy(true);setError('')
    try{const session=await api<Auth>('/auth/'+(register?'register':'login'),{email,password});setAuth(session);setPassword('');if(pending){setPending(null);await hold(pending,session)}}catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  async function fresh(session:Auth):Promise<Auth>{
    if(Date.parse(session.expiresAt)-Date.now()>30000)return session
    const renewed=await api<Auth>('/auth/refresh',{refreshToken:session.refreshToken})
    setAuth(renewed);return renewed
  }
  async function hold(j:Journey,session=auth){
    if(!session){setPending(j);setError('Sign in or create a demo account to reserve these seats.');return}
    setBusy(true);setError('')
    try{session=await fresh(session);const legs=j.legs.map(({bus,seat,start,end})=>({bus,seat,start,end}));const signature=JSON.stringify(legs);if(holdKey.current?.signature!==signature)holdKey.current={signature,key:crypto.randomUUID()};setBooking(await api<Booking>('/holds',legs,session.token,{'Idempotency-Key':holdKey.current.key}));holdKey.current=null;setTicket(null);setNow(Date.now())}
    catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  async function confirm(){
    if(!auth||!booking)return
    setBusy(true);setError('')
    try{const session=await fresh(auth);setBooking(await api<Booking>('/holds/'+booking.id+'/confirm',{},session.token))}catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  async function ask(){
    const controller=new AbortController();activeStream.current=controller
    setAsking(true);setAskError('');setReply(null)
    try{
      const session=auth?await fresh(auth):null
      const response=await fetch('/api/assistant/stream',{method:'POST',signal:controller.signal,headers:{'Content-Type':'application/json','Accept':'text/event-stream',...(session?{Authorization:'Bearer '+session.token}:{})},body:JSON.stringify({question})})
      if(!response.ok||!response.body)throw new Error('Assistant request failed ('+response.status+')')
      const reader=response.body.getReader(),decoder=new TextDecoder()
      let buffer='',current:Reply={answer:'',mode:'',sources:[],routes:[]},hasResult=false
      while(true){
        const {done,value}=await reader.read()
        buffer+=decoder.decode(value,{stream:!done})
        buffer=buffer.replace(/\r\n/g,'\n')
        let split:number
        while((split=buffer.indexOf('\n\n'))>=0){
          const block=buffer.slice(0,split);buffer=buffer.slice(split+2)
          const kind=block.split('\n').find(line=>line.startsWith('event:'))?.slice(6).trim()
          const data=block.split('\n').filter(line=>line.startsWith('data:')).map(line=>line.slice(5).trimStart()).join('\n')
          if(!data)continue
          const payload=JSON.parse(data)
          if(kind==='meta'||kind==='result'){current=payload as Reply;hasResult=true;setReply(current)}
          else if(kind==='sources'&&hasResult){current={...current,sources:payload as Source[]};setReply(current)}
          else if(kind==='delta'&&hasResult){current={...current,answer:current.answer+payload};setReply(current)}
        }
        if(done)break
      }
      if(!hasResult)throw new Error('No response received')
    }catch(e){if(!controller.signal.aborted)setAskError((e as Error).message)}finally{activeStream.current=null;setAsking(false)}
  }
  async function fetchTicket(){
    if(!auth||!booking)return
    try{const session=await fresh(auth);setTicket(await api<{bookingId:string,issuedAt:string}>('/bookings/'+booking.id+'/ticket',undefined,session.token));setError('')}catch(e){setError((e as Error).message)}
  }
  async function uploadPolicy(){
    if(!auth||!policyFile)return
    setUploading(true);setPolicyError('')
    try{
      const session=await fresh(auth),form=new FormData();form.append('file',policyFile)
      const res=await fetch('/api/operator/documents',{method:'POST',headers:{Authorization:'Bearer '+session.token},body:form})
      if(!res.ok)throw new Error('Upload failed ('+res.status+')')
      setPolicyJob(await res.json() as PolicyJob)
    }catch(e){setPolicyError((e as Error).message)}finally{setUploading(false)}
  }
  async function checkPolicy(){
    if(!auth||!policyJob)return
    try{const session=await fresh(auth);setPolicyJob(await api<PolicyJob>('/operator/documents/'+policyJob.id,undefined,session.token));setPolicyError('')}catch(e){setPolicyError((e as Error).message)}
  }
  const remaining=booking?.expiresAt?Math.max(0,Math.ceil((Date.parse(booking.expiresAt)-now)/1000)):0
  const liveHold=booking?.state==='HELD'&&remaining>0
  return <main>
    <nav><a href="/" className="brand"><span className="mark">↝</span> RouteWeave</a><span className="nav-note">Sample intercity network</span>{auth&&<button className="secondary" onClick={()=>{activeStream.current?.abort();setAuth(null);setBooking(null);setPending(null);setTicket(null);setReply(null);setPolicyJob(null);setPolicyFile(null);setPolicyError('');holdKey.current=null}}>Sign out</button>}</nav>
    <div className="hero"><div><p className="eyebrow">Seat-aware travel planning</p><h1>Find a seat<br/>all the way.</h1><p>When a bus has no single seat for your entire trip, connect the available segments without losing your journey.</p></div><div className="hero-route"><span>Pune</span><i/><span>Sambhajinagar</span><i/><span>Nagpur</span></div></div>
    <form className="search" onSubmit={e=>{e.preventDefault();void search()}}>
      <label>From<select value={from} onChange={e=>setFrom(e.target.value)}>{cities.map(c=><option key={c}>{c}</option>)}</select></label>
      <button type="button" className="swap" aria-label="Swap cities" onClick={()=>{setFrom(to);setTo(from)}}>⇄</button>
      <label>To<select value={to} onChange={e=>setTo(e.target.value)}>{cities.map(c=><option key={c}>{c}</option>)}</select></label>
      <button className="primary" disabled={busy||from===to}>Find routes</button>
    </form>
    <div className="examples"><span>Try an example:</span><button onClick={()=>{setFrom('Sambhajinagar');setTo('Pune');void search('Sambhajinagar','Pune')}} disabled={busy}>Bus transfer</button><button onClick={()=>{setFrom('Pune');setTo('Nagpur');void search('Pune','Nagpur')}} disabled={busy}>Seat change</button></div>
    {error&&<p role="alert" className="error">{error}</p>}
    <div className="layout"><section aria-live="polite"><h2>Journey options</h2>
      {!searched&&<p className="muted">Choose your departure and destination to check available seats.</p>}
      {busy&&<p>Working…</p>}
      {searched&&!busy&&!routes.length&&<p>No routes found for this pair.</p>}
      {routes.map((r,i)=><RouteCard key={i} route={r} disabled={busy||!!liveHold} hold={()=>void hold(r)}/>)}
    </section><aside>
      {!auth?<section className="panel"><h2>Passenger account</h2><p className="muted">Use a demo email and password to hold an itinerary.</p><form onSubmit={e=>{e.preventDefault();void login(false)}}>
        <label>Email<input required type="email" value={email} onChange={e=>setEmail(e.target.value)}/></label>
        <label>Password<input required minLength={8} type="password" value={password} onChange={e=>setPassword(e.target.value)}/></label>
        <div className="actions"><button className="primary" disabled={busy}>Sign in</button><button type="button" className="secondary" disabled={busy||!email||password.length<8} onClick={()=>void login(true)}>Register</button></div>
      </form></section>:<section className="panel"><h2>Passenger</h2><p>{auth.email}</p>{!booking&&<p className="muted">Select a route to make a reservation.</p>}</section>}
      {booking&&<section className="panel booking"><h2>{booking.state==='CONFIRMED'?'Booking confirmed':liveHold?'Seats held':'Hold expired'}</h2><p>{booking.itinerary.legs.map(l=>l.bus+' / seat '+l.seat).join(' → ')}</p><strong>{money(booking.itinerary.fare)}</strong>
        {liveHold&&<><p className="timer">{Math.floor(remaining/60)}:{String(remaining%60).padStart(2,'0')} remaining</p><button className="primary" disabled={busy} onClick={()=>void confirm()}>Simulate payment &amp; confirm</button></>}
        <small>Reference: {booking.id}</small>{booking.state==='CONFIRMED'&&<><button className="secondary" onClick={()=>void fetchTicket()}>Get generated ticket</button>{ticket&&<p>Ticket issued: {new Date(ticket.issuedAt).toLocaleString()}</p>}</>}
      </section>}
      {auth&&['OPERATOR','ADMIN'].includes(accountRole(auth.token))&&<section className="panel"><h2>Operator policies</h2><p className="muted">Upload public fictional travel policies only. PDF or text, up to 2 MB.</p>
      <label>Policy document<input type="file" accept=".pdf,.txt,application/pdf,text/plain" onChange={e=>setPolicyFile(e.target.files?.[0]||null)}/></label>
      <button className="primary" disabled={!policyFile||uploading} onClick={()=>void uploadPolicy()}>{uploading?'Submitting…':'Queue policy'}</button>
      {policyError&&<p role="alert" className="error">{policyError}</p>}
      {policyJob&&<div aria-live="polite"><p>{policyJob.filename}: <strong>{policyJob.state}</strong></p><small>{policyJob.chunks} chunks · {policyJob.attempts} attempts</small>{policyJob.error&&<p>{policyJob.error}</p>}<button className="secondary" onClick={()=>void checkPolicy()}>Refresh status</button></div>}
      </section>}
      <section className="panel assistant"><h2>Travel assistant</h2><p className="muted">Ask about a journey or the sample operator's luggage and transfer policies.</p><textarea maxLength={500} rows={4} value={question} onChange={e=>setQuestion(e.target.value)}/><button className="primary" disabled={asking||!question.trim()} onClick={()=>void ask()}>{asking?'Looking up policies…':'Ask'}</button>
        {asking&&<button className="secondary" onClick={()=>activeStream.current?.abort()}>Stop response</button>}
        {askError&&<p role="alert" className="error">{askError}</p>}
        {reply&&<div aria-live="polite"><p>{reply.answer}</p><small>{reply.mode==='RAG'?'AI answer with retrieved sources':'Retrieved policy excerpts'}</small>
          {reply.sources.map(s=><details key={s.id}><summary>{s.section} · {s.id}</summary><p>{s.content}</p><small>Weave Demo · version {s.version}{s.page?' · page '+s.page:''}</small></details>)}
          {reply.routes.length>0&&<button className="secondary" onClick={()=>{setRoutes(reply.routes);setSearched(true);setFrom(reply.routes[0].legs[0].from);setTo(reply.routes[0].legs.at(-1)!.to)}}>View matching routes</button>}
        </div>}
      </section>
    </aside></div>
    <footer>RouteWeave · Fictional schedules and policies · All bookings are simulated</footer>
  </main>
}
createRoot(document.getElementById('root')!).render(<App/>)
