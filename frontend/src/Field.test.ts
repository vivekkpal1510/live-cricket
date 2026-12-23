import {expect,test} from 'vitest'
import {trajectory} from './Field'
import type {Ball} from './live'

const ball={seq:3,isLegal:true,isWicket:false,runs:1} as Ball
test('shot lengths follow the result, including the rope and a six beyond it',()=>{
  const distances=[1,2,3,4,6].map(runs=>{
    const {end:[x,y]}=trajectory({...ball,runs})
    return Math.round(Math.hypot(x-150,y-150))
  })
  expect(distances).toEqual([79,103,123,142,156])
})
test('wides miss the bat, dots stay on the pitch and wickets reach the stumps',()=>{
  expect(trajectory({...ball,isLegal:false,extraType:'wide'}).contact[0]).not.toBe(150)
  expect(trajectory({...ball,runs:0}).end[1]).toBeGreaterThan(116)
  expect(trajectory({...ball,isWicket:true}).end).toEqual([150,98])
})
