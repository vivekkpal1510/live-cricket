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
    <path ref={trail} stroke="#fffbc5" strokeWidth="1.7" strokeLinecap="round" strokeDasharray="2 4" opacity=".9"/>
    <circle ref={shadow} r="5" fill="#102d1d" opacity=".35"/>
    <g className="match-ball" ref={dot}>
      <circle r="5.6" fill="#ee3932" stroke="white" strokeWidth="1.35"/>
      <path d="M-4 -3 Q1 -1 4 3" fill="none" stroke="white" strokeWidth=".9"/>
    </g>
  </>
}

// Illustrative fielding positions, independent of the scored outcome.
const fielders=[[150,37],[97,76],[62,139],[49,219],[108,245],[210,259],[223,176],[263,134],[210,88],[192,56]]

function Player({x,y,blue,small=false}:{x:number;y:number;blue:boolean;small?:boolean}) {
  return <g transform={`translate(${x} ${y}) scale(${small ? .6 : 1})`}>
    <ellipse cy="7" rx="9" ry="4" fill="#092d24" opacity=".35"/>
    <rect x="-9" y="-5" width="18" height="13" rx="5" fill={blue?'#1d57cc':'#d93044'} stroke="white" strokeWidth="1.2"/>
    <circle r="5.6" cy="-3" fill={blue?'#173783':'#92243e'}/>
    <path d="M-5-2q5-3 10 0v3Q0 4-5 1" fill={blue?'#539dff':'#ff6670'}/>
  </g>
}

export function Field({ball,batting}:{ball?:Ball;batting?:string}) {
  const goaBatting=batting==='Goa'
  return <div className="ground">
    <svg className="field" viewBox="-17 -17 334 334" role="img"
      aria-label={ball?'Illustrated delivery from '+ball.bowler+' to '+ball.striker:'Waiting for play'}>
      <defs>
        <pattern id="grass" width="38" height="38" patternUnits="userSpaceOnUse" patternTransform="rotate(32)">
          <rect width="19" height="38" fill="#fff" opacity=".065"/>
        </pattern>
        <radialGradient id="turf">
          <stop stopColor="#61ab52"/><stop offset=".77" stopColor="#338c48"/><stop offset="1" stopColor="#19663c"/>
        </radialGradient>
        <linearGradient id="pitch">
          <stop stopColor="#cca768"/><stop offset=".45" stopColor="#f1d69c"/><stop offset="1" stopColor="#d4b274"/>
        </linearGradient>
        <pattern id="seats" width="11" height="7" patternUnits="userSpaceOnUse">
          <path d="M0 1h2m3 3h2m1-3h1" stroke="#b1dbce" strokeWidth="1.4" opacity=".3"/>
          <path d="M1 5h1m2-3h1m4 3h2" stroke="#fff5bb" opacity=".5"/>
        </pattern>
      </defs>
      <g fill="none" transform="translate(150 150)">
        <circle r="200" stroke="url(#seats)" strokeWidth="98"/>
        {[163,180,202,225].map(r=><circle key={r} r={r} stroke="#071f24" strokeWidth="4"/>)}
        <circle r="208" stroke="#071f24" strokeWidth="107" strokeDasharray="5 49.45"/>
        <circle r="154" stroke="#b1ebeb" strokeWidth="2" strokeDasharray="23 4" opacity=".65"/>
        <circle r="150" stroke="#12352c" strokeWidth="5"/>
      </g>
      <circle cx="150" cy="150" r="148" fill="url(#turf)"/>
      <circle cx="150" cy="150" r="148" fill="url(#grass)"/>
      <circle cx="150" cy="150" r="142" fill="none" stroke="#ffffffcf" strokeWidth="1.3"/>
      <rect x="67" y="47" width="166" height="206" rx="83" fill="#ffffff08" stroke="#ffffffbb" strokeDasharray="4 4"/>
      <rect x="128" y="85" width="44" height="130" rx="2" fill="#74612a" opacity=".35"/>
      <rect x="132" y="88" width="36" height="124" rx="1" fill="url(#pitch)"/>
      <path stroke="#fff9e8" fill="none" d="M132 109h36 M132 191h36 M140 94v15 M160 94v15 M140 191v15 M160 191v15"/>
      {ball && <>
        {fielders.map(([x,y])=><Player key={x} x={x} y={y} blue={!goaBatting} small/>)}
        <Player x={150} y={102} blue={goaBatting}/>
        <Player x={150} y={198} blue={!goaBatting}/>
        {[ball.striker,ball.bowler].map((name,i)=>
          <g key={i} transform={`translate(150 ${i?229:71})`}>
            <rect x="-30" y="-10" width="60" height="20" rx="6" fill="#0b2626" opacity=".91"/>
            <text y="4" fill="white" textAnchor="middle" fontSize="12" fontWeight="700">{name}</text>
          </g>)}
        <Flight key={ball.seq} ball={ball}/>
      </>}
    </svg>
  </div>
}
