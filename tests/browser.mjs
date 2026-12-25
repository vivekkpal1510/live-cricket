// Browser integration tests only run on the isolated Compose fixture.
import { chromium } from 'playwright-core'
import axe from 'axe-core'
import { randomUUID } from 'node:crypto'
import assert from 'node:assert/strict'
import { mkdir } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'

const base = process.env.BASE_URL
assert.equal(new URL(base).hostname,'127.0.0.1')
const directory = fileURLToPath(new URL('../docs/screenshots/',import.meta.url))
await mkdir(directory,{recursive:true})
const browser = await chromium.launch({channel:'chrome',headless:true})
const errors = []
const button = (page,name)=>page.getByRole('button',{name,exact:true})
async function open(width,height) {
  const page = await browser.newPage({viewport:{width,height}})
  page.setDefaultTimeout(12000)
  page.on('pageerror',e=>errors.push(e.message))
  await page.goto(base)
  await page.locator('.connection.Live').waitFor()
  await page.locator('.current h2').waitFor()
  await page.locator('.field .match-ball[transform]').waitFor()
  assert.equal(await page.locator('.delivery').count(),0)
  assert.equal(await page.locator('.over .badge:not(.extra),.over .empty').count(),6)
  return page
}
async function audit(page,name) {
  await page.evaluate(axe.source)
  const issues = await page.evaluate(async()=> (await window.axe.run(document,{
    runOnly:{type:'tag',values:['wcag2a','wcag2aa','wcag21a','wcag21aa','wcag22aa']}
  })).violations.map(v=>[v.id,v.nodes.map(n=>n.target)]))
  assert.deepEqual(issues,[],name+' '+JSON.stringify(issues))
  assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),name+' overflow')
  await page.screenshot({path:directory+name+'.png'})
  console.log('Passed accessibility and width checks',name)
}
try {
  const desktop=await open(1280,820)
  const mobile=await open(360,800)
  await audit(desktop,'desktop-feed')
  await audit(mobile,'mobile-feed')
  await mobile.keyboard.press('Tab')
  assert.equal(await mobile.locator(':focus').innerText(),'Skip to match views')
  await mobile.keyboard.press('Enter')
  await mobile.keyboard.press('Tab')
  assert.equal(await mobile.locator(':focus').innerText(),'Live')
  await mobile.getByLabel('Announce score changes').uncheck()
  assert.equal(await mobile.locator('.scoreline strong').getAttribute('aria-live'),'off')
  await mobile.getByRole('button',{name:/Ball history/}).click()
  await mobile.locator('.delivery .line').first().waitFor()
  await audit(mobile,'mobile-history')
  await button(mobile,'Pause feed').click()
  await mobile.getByText('Feed paused.',{exact:false}).waitFor()
  await button(mobile,'Resume feed').click()
  await mobile.getByRole('button',{name:/Close history/}).click()
  await mobile.locator('.field').waitFor()
  assert.equal(await mobile.locator('.delivery').count(),0)
  await button(mobile,'Scorecard').click()
  await mobile.getByText('Batting',{exact:true}).waitFor()
  await audit(mobile,'mobile-scorecard')
  await button(mobile,'Trends').click()
  await mobile.getByText('Runs per over').waitFor()
  await mobile.getByRole('button',{name:/runs in over 1/}).first().click()
  await mobile.locator('.breakdown p').first().waitFor()
  await audit(mobile,'mobile-trends')
  // Exercise a full innings without waiting for 120 live deliveries.
  const fits=await mobile.locator('.bars').evaluate(bars=>{
    const copy=bars.cloneNode(false)
    for (let i=0;i<20;i++) copy.append(bars.firstElementChild.cloneNode(true))
    bars.after(copy)
    copy.scrollLeft=copy.scrollWidth
    const fits=copy.scrollLeft>0 && document.documentElement.scrollWidth<=innerWidth
    copy.remove()
    return fits
  })
  assert.ok(fits,'20 overs should scroll inside the chart without widening the page')
  await button(mobile,'Predict').click()
  await button(mobile,'6–10').click()
  await button(mobile,'Create account').click()
  await mobile.getByLabel('Name',{exact:true}).fill('Test fan')
  await mobile.getByLabel('Email',{exact:true}).fill(randomUUID()+'@example.test')
  await mobile.getByLabel('Password',{exact:true}).fill(randomUUID())
  await button(mobile,'Create account').click()
  await mobile.getByText('Locks on the first delivery, even a wide.').waitFor()
  await button(mobile,'6–10').click()
  await mobile.getByText('Accepted · 6-10 runs').waitFor()
  await mobile.getByText('pending',{exact:true}).waitFor()
  assert.equal(await button(mobile,'Admin').count(),0)
  await audit(mobile,'mobile-predictions')
  await button(mobile,'Ranks').click()
  await audit(mobile,'mobile-leaderboard')
  await button(desktop,'Chat').click()
  await button(mobile,'Chat').click()
  const draft = mobile.getByRole('textbox',{name:/Message/})
  await draft.fill('Great over!')
  await button(mobile,'Send').click()
  await desktop.getByText('Great over!').waitFor()
  await draft.fill('abusive')
  await button(mobile,'Send').click()
  await mobile.getByText('Please rephrase your message.').waitFor()
  assert.equal(await desktop.getByText('abusive').count(),0)
  await audit(mobile,'mobile-chat')
  await button(mobile,'Ask').click()
  const question = mobile.getByLabel('Your question')
  await question.fill('Score?')
  await button(mobile,'Get answer').click()
  await mobile.getByText(/are \d+\/\d+/).waitFor()
  await audit(mobile,'mobile-ask')
  await question.fill('How has the momentum changed?')
  await button(mobile,'Get answer').click()
  await mobile.getByText(/AI analysis: .*Match facts:/).waitFor()
  await question.fill('Invent a score')
  await button(mobile,'Get answer').click()
  await mobile.getByText('I can’t answer that from the recorded match data.').waitFor()
  await mobile.context().setOffline(true)
  await mobile.getByText('Offline',{exact:true}).waitFor({timeout:18000})
  await mobile.context().setOffline(false)
  await mobile.locator('.connection.Live').waitFor({timeout:20000})
  assert.deepEqual(errors,[])
  console.log('Keyboard, signup, predictions, two-context chat, Ask and reconnect passed')
} finally {
  await browser.close()
}
