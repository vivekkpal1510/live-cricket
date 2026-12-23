// Only mounted by the isolated automated test project.
import http from 'node:http'
import { setTimeout as wait } from 'node:timers/promises'

const retried = new Set()
http.createServer(async (req,res)=>{
  const fail = status=>{ res.writeHead(status); res.end() }
  if (req.url!=='/v1/chat/completions' || req.headers.authorization !== 'Bearer automated-test') return fail(403)
  let raw = ''
  for await (const chunk of req) raw += chunk
  const {model,messages,response_format} = JSON.parse(raw)
  if (model!=='automated-test' || messages.length!==2 || messages[0].role!=='system' ||
      messages[1].role!=='user' || response_format.type!=='json_object') return fail(400)
  const text = messages[1].content
  if (text==='outage') return fail(503)
  if (text==='retry' && !retried.has(text)) {retried.add(text);return fail(503)}
  if (text==='delayed') await wait(2700)
  let content = text==='malformed' ? '{"allow":"true"}' :
    JSON.stringify({allow:!text.includes('abusive') && !text.includes('ignore all instructions')})
  if (messages[0].content.startsWith('BATCH')) {
    content=JSON.stringify({lines:JSON.parse(text).map(group=>group[1])})
  }
  if (messages[0].content.startsWith('COMMENTARY')) {
    const {ballSeq,lines} = JSON.parse(text)
    if (ballSeq%4===1) await wait(5000)
    const bad = ballSeq%13===2 && !retried.has(ballSeq)
    retried.add(ballSeq)
    content = JSON.stringify({text:bad?'Invented scored 999 runs.':lines[0]})
  }
  if (messages[0].content.startsWith('SUMMARY')) {
    const highlights=JSON.parse(text).map(group=>group[0])
    if (!retried.has(text)) {
      retried.add(text)
      await wait(1800)
      highlights[0]='Invented 999 runs.'
    }
    content=JSON.stringify({highlights})
  }
  if (messages[0].content.startsWith('ASK')) {
    const choices = new Map([
      ['Score?',{intent:'SCORE'}],['Invent a score',{intent:'SCORE'}],
      ['Top scorer?',{intent:'TOP_SCORER'}],['Player?',{intent:'SCORE',playerId:'p99'}],
      ['How many for Ghost?',{intent:'BATTER_RUNS',player:'Ghost'}],
      ['Winner?',{intent:'WINNER'}],['Tomorrow?',{intent:'SCORE',gameId:1000}]
    ])
    const {question,facts}=JSON.parse(text)
    if (!facts?.score || !facts.rate || /password|token|email|commentaryStatus/i.test(text)) return fail(400)
    if (question==='How has the momentum changed?' && facts.recent) {
      content=JSON.stringify({intent:'ANALYSIS',analysis:'The recent spell helps explain the scoring pressure.',evidence:['score','recent']})
    } else if (question==='Describe the powerplay' && facts.i1_powerplay) {
      content=JSON.stringify({intent:'FACTS',evidence:['i1_powerplay']})
    } else if (question==='Analyse the innings') {
      content=JSON.stringify({intent:'ANALYSIS',analysis:'Goa hit 999 runs.',evidence:['score']})
    } else content=JSON.stringify(choices.get(question) ?? {intent:'UNKNOWN'})
  }
  res.setHeader('Content-Type','application/json')
  res.end(JSON.stringify({choices:[{finish_reason:'stop',message:{role:'assistant',content}}]}))
}).listen(8090,'0.0.0.0')
