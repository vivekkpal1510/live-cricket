const paths = {
  Live:'M10 9a4 4 0 0 0 0 6m4-6a4 4 0 0 1 0 6M7 5.5a8.5 8.5 0 0 0 0 13m10-13a8.5 8.5 0 0 1 0 13M12 12h.01',
  Predict:'M21 12a9 9 0 1 1-9-9m5 9a5 5 0 1 1-5-5m0 5 9-9m-4 1v3h3',
  Ranks:'M7 4h10v5a5 5 0 0 1-10 0zM7 6H3q0 6 5 6m9-6h4q0 6-5 6m-4 2v6m-4 0h8',
  Chat:'M4 20l1-5a9 8 0 1 1 4 4zM8 11h.01M12 11h.01M16 11h.01',
  Ask:'m10 4 2.5 6L19 13l-6.5 2.5L10 22l-2.5-6.5L1 13l6.5-3zM19 2v6m-3-3h6',
  Account:'M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM4 21a8 7 0 0 1 16 0',
  Trends:'M4 19V5m0 14h16M7 14l5-5 3 3 6-7',
  Scorecard:'M3 4h18v16H3zM3 9h18M3 14h18M10 9v11',
  Admin:'M3 12h4l3-8 4 16 3-8h4',
  History:'M3 11a9 9 0 1 1 2 7M3 5v6h6m3-4v5l3 2',
  Sound:'M3 9h4l5-4v14l-5-4H3zM16 9q3 3 0 6m3-9q6 6 0 12',
}
export function Icon({name}:{name:keyof typeof paths}) {
  return <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.85" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[name]}/></svg>
}

export function Crest({team}:{team:string}) {
  const goa=team==='Goa'
  return <svg aria-hidden="true" width="36" height="40" viewBox="0 0 36 40">
    <path d="M18 1 34 6V19Q33 31 18 39Q3 31 2 19V6Z" fill={goa?'#184ca1':'#ab2233'}/>
    <path d="M18 4 31 8V19Q30 29 18 35Q6 29 5 19V8Z" fill={goa?'#227ad5':'#e53942'} stroke="#ffffff88"/>
    {goa?<><circle fill="#ffdb68" cx="18" cy="15" r="5"/>
      <path fill="none" stroke="white" strokeWidth="2.3" d="M6 21q5-4 12 0t12 0M9 26q4-3 9 0t9 0"/></>:
      <path fill="#fff2cf" d="M9 25V13h2v2h2v-2h2v4h1v-6h1l1-3 1 3h1v6h1v-4h2v2h2v-2h2v12h-6v-3q0-2-3-3-3 1-3 3v3Z"/>}
  </svg>
}
