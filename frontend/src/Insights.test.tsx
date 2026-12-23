// @vitest-environment jsdom
import {render, fireEvent, screen, cleanup} from '@testing-library/react'
import {afterEach, expect, test, vi} from 'vitest'
import {inningsStats} from './Insights'
import {accuracy} from './Reports'
import {Voice,call} from './Voice'
import type {Ball} from './live'

const ball={striker:'Asha',bowler:'Jay',over:1,runs:4,extras:0,isLegal:true,seq:1} as Ball
afterEach(()=>{ cleanup();vi.unstubAllGlobals() })

test('extras, wickets and partnerships use the correct delivery counts',()=>{
  const stats=inningsStats([ball,{...ball,runs:0,isLegal:false,extras:1,extraType:'wide'},
    {...ball,runs:0,isLegal:false,extras:1,extraType:'no-ball'},
    {...ball,isWicket:true,runs:0},{...ball,striker:'Mira',runs:6,over:2}])
  expect(stats.overs).toEqual([6,6])
  expect(stats.bat.get('Asha')).toEqual({runs:4,balls:3,fours:1,sixes:0,out:'Jay'})
  expect(stats.bowl.get('Jay')).toEqual({balls:3,runs:12,wickets:1,extras:2})
  expect(stats.stand).toBe(6)
  expect(stats.legal).toBe(1)
})
test('pending and void picks do not break a streak or count against accuracy',()=>{
  const pick={gameId:1,innings:1,over:1,bucket:'11+',status:'scored',points:10,runs:14}
  expect(accuracy([{...pick,status:'pending'},pick,{...pick,status:'void'},pick,{...pick,points:3},pick]))
    .toEqual({total:4,exact:3,streak:2})
})
test('voice is opt-in, ignores repeat frames and stops when switched off',()=>{
  const synth={speak:vi.fn(),getVoices:()=>[],cancel:vi.fn()}
  vi.stubGlobal('speechSynthesis',synth)
  vi.stubGlobal('SpeechSynthesisUtterance',class {constructor(public text:string){}})
  const {rerender}=render(<Voice active ball={ball}/>)
  expect(synth.speak).not.toHaveBeenCalled()
  const select=screen.getByLabelText('Voice commentary')
  fireEvent.change(select,{target:{value:'hi-IN'}})
  expect(synth.speak.mock.calls[0][0].text).toContain('चौका')
  rerender(<Voice active ball={{...ball}}/>)
  expect(synth.speak).toHaveBeenCalledTimes(1)
  rerender(<Voice active ball={{...ball,seq:2}}/>)
  expect(synth.speak).toHaveBeenCalledTimes(2)
  fireEvent.change(select,{target:{value:''}})
  rerender(<Voice active ball={{...ball,seq:3}}/>)
  expect(synth.speak).toHaveBeenCalledTimes(2)
  expect(call({...ball,isWicket:true},false)).toContain('Out')
})
