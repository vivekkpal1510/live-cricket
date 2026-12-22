// A native Node WebSocket need not send Origin. Also exercise the browser handshake.
import {get} from 'node:https'
import {randomBytes} from 'node:crypto'
import assert from 'node:assert/strict'
const base=process.env.BASE_URL
const {matches}=await (await fetch(base+'/api/matches')).json()
const url=base+'/ws?matchId=demo&since='+matches[0].lastSeq
const status=origin=>new Promise((resolve,reject)=>{
  const req=get(url,{headers:{
    Connection:'Upgrade',Upgrade:'websocket',Origin:origin,
    'Sec-WebSocket-Version':'13','Sec-WebSocket-Key':randomBytes(16).toString('base64')
  }},res=>{res.resume();resolve(res.statusCode)})
  req.on('error',reject)
  req.on('upgrade',(res,socket)=>{socket.destroy();resolve(res.statusCode)})
  req.setTimeout(8000,()=>req.destroy(Error('Handshake timeout')))
})
assert.equal(await status(base),101)
assert.equal(await status('https://unrelated.invalid'),403)
console.log('Same-origin TLS upgrade accepted and foreign origin refused')
