import {Icon} from './MatchArt'
import {useEffect, useRef, useState} from 'react'
import type {Ball} from './live'

export function call(b:Ball, hindi:boolean) {
  if (hindi) {
    const result=b.isWicket?'आउट':b.extraType==='wide'?'वाइड':!b.isLegal?'नो बॉल':
      b.runs===6?'छक्का':b.runs===4?'चौका':b.runs?b.runs+' रन':'कोई रन नहीं'
    return b.striker+'। '+result
  }
  return b.striker+'. '+(b.isWicket?'Out!':b.extraType==='wide'?'Wide':!b.isLegal?'No ball':
    b.runs===6?'Six!':b.runs===4?'Four!':b.runs===0?'Dot ball':b.runs===1?'One run':b.runs+' runs')
}

export function Voice({ball,active}:{ball?:Ball;active:boolean}) {
  const [lang,setLang]=useState('')
  const [error,setError]=useState('')
  const previous=useRef(0)
  const enabled=useRef('')
  const supported=typeof window.speechSynthesis!=='undefined' && typeof SpeechSynthesisUtterance!=='undefined'
  function speak(b:Ball,language:string) {
    const synth=window.speechSynthesis
    const line=new SpeechSynthesisUtterance(call(b,language==='hi-IN'))
    line.lang=language
    const voices=synth.getVoices()
    const voice=voices.find(v=>v.lang===language)??voices.find(v=>v.lang.startsWith(language.slice(0,2)))
    if (voice) line.voice=voice
    else if (voices.length) {
      setError('Install a voice for this language on your device.')
      setLang('')
      enabled.current=''
      return
    }
    line.onerror=e=>{
      if (enabled.current!==language || ['interrupted','canceled'].includes(e.error)) return
      setError('Speech unavailable. Check your device voices and try again.')
      setLang('')
      enabled.current=''
    }
    synth.cancel()
    synth.speak(line)
  }
  useEffect(()=>{
    if (!lang || !active || !ball || previous.current>=ball.seq) return
    previous.current=ball.seq
    speak(ball,lang)
  },[ball,active,lang])
  useEffect(()=>()=>{
    if (enabled.current) {enabled.current='';window.speechSynthesis.cancel()}
  },[])
  return <div className="voice">
    <label><span><Icon name="Sound"/>Voice commentary</span>
      <select disabled={!supported} value={lang} onChange={e=>{
        const next=e.target.value
        enabled.current=next
        window.speechSynthesis.cancel()
        setLang(next)
        setError('')
        if (next && ball && active) {
          previous.current=ball.seq
          speak(ball,next)
        }
      }}>
        <option value="">Off</option><option value="en-IN">English</option><option value="hi-IN">हिन्दी</option>
      </select>
    </label>
    {!supported?<small>Speech unavailable in this browser.</small>:error?<small role="alert">{error}</small>:null}
  </div>
}
