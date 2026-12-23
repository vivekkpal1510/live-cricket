import {useEffect,useRef} from 'react'
import type {Ball} from './live'

// Direction is illustrative. The simulation records outcomes, not shot coordinates.
export function trajectory(b:Ball) {
  const side=b.seq%2 ? 1 : -1
  const angle=((b.seq*137)%120-60)*Math.PI/180
  const radius=b.runs===6?156:b.runs===4?142:b.runs===3?123:b.runs===2?103:79
  const end=b.isWicket?[150,98]:!b.isLegal?[150+side*(b.extraType==='wide'?37:19),67]:
    !b.runs?[150+side*17,139]:[150+side*radius*Math.cos(angle),150+radius*Math.sin(angle)]
  return {end,contact:[150+(b.extraType==='wide'?side*28:0),116]}
}

function Flight({ball}:{ball:Ball}) {
  const dot=useRef<SVGGElement>(null)
  const trail=useRef<SVGPathElement>(null)
  const shadow=useRef<SVGCircleElement>(null)
  useEffect(()=>{
    const {contact:[cx,cy],end:[ex,ey]}=trajectory(ball)
    const reduce=window.matchMedia('(prefers-reduced-motion: reduce)')
    const start=performance.now()
    const duration=ball.isWicket?240:ball.runs>=4?1060:650
    let frame=0
    function draw(now:number) {
      if (!dot.current || !trail.current || !shadow.current) return
      const elapsed=reduce.matches?2000:now-start
      const pitch=Math.min(1,elapsed/580)
      const progress=Math.min(1,Math.max(0,(elapsed-580)/duration))
      const shot=ball.runs===6?progress:1-(1-progress)**2
      const x=150+(cx-150)*pitch+(ex-cx)*shot
      const y=183+(cy-183)*pitch+(ey-cy)*shot
      const bounce=pitch<.7?9*Math.sin(Math.PI*pitch/.7):4*Math.sin(Math.PI*(pitch-.7)/.3)
      const height=progress===0?bounce:ball.runs===6?31*Math.sin(progress*Math.PI):
        (ball.runs?10:3)*Math.abs(Math.sin(progress*Math.PI*2))*(1-progress)
      dot.current.setAttribute('transform','translate('+x+' '+(y-height)+') rotate('+elapsed*.55+') scale('+(1+height/55)+')')
      shadow.current.setAttribute('transform','translate('+x+' '+(y+2)+')')
      trail.current.setAttribute('d',progress===0?'M150 183 L'+x+' '+y:'M'+cx+' '+cy+' L'+x+' '+y)
      if (progress<1) frame=requestAnimationFrame(draw)
    }
    draw(start)
    return ()=>cancelAnimationFrame(frame)
  },[ball.seq])
  return <>
    <path ref={trail} stroke="#fff" strokeWidth="1.6" strokeLinecap="round" strokeDasharray="2 4" opacity=".9"/>
    <circle ref={shadow} r="5" fill="#102d1d" opacity=".35"/>
    <g ref={dot}>
      <circle r="5.6" fill="#dc3430" stroke="white" strokeWidth="1.35"/>
      <path d="M-4 -3 Q1 -1 4 3" fill="none" stroke="white" strokeWidth=".9"/>
    </g>
  </>
}

export function Field({ball}:{ball?:Ball}) {
  return <svg className="field" viewBox="-12 -12 324 324" role="img"
    aria-label={ball?'Illustrated delivery from '+ball.bowler+' to '+ball.striker:'Waiting for play'}>
    <defs>
      <pattern id="grass" width="48" height="48" patternUnits="userSpaceOnUse" patternTransform="rotate(28)">
        <rect width="24" height="48" fill="#fff" opacity=".035"/>
      </pattern>
    </defs>
    <circle cx="150" cy="150" r="148" fill="#277642"/>
    <circle cx="150" cy="150" r="148" fill="url(#grass)"/>
    <circle cx="150" cy="150" r="142" fill="none" stroke="#ffffff99" strokeWidth="1"/>
    <circle cx="150" cy="150" r="89" fill="#ffffff05" stroke="white" strokeDasharray="5 6"/>
    <rect x="132" y="88" width="36" height="124" rx="4" fill="#debf84"/>
    <path stroke="#fff9e8" fill="none" d="M132 109h36 M132 191h36 M140 94v15 M160 94v15 M140 191v15 M160 191v15"/>
    {ball && <>
      <g fill="white" textAnchor="middle" fontSize="13" fontWeight="700">
        <text x="150" y="79">{ball.striker}</text>
        <text x="150" y="232">{ball.bowler}</text>
      </g>
      <circle cx="150" cy="102" r="9.6" fill="#142441"/>
      <circle cx="150" cy="198" r="9.6" fill="#b92924"/>
      <Flight key={ball.seq} ball={ball}/>
    </>}
  </svg>
}
