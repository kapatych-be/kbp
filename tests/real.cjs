// Run with jsdom installed, passing saved search and Л-591 HTML files from December 2026.
const fs = require('node:fs')
const assert = require('node:assert/strict')
const { JSDOM } = require('jsdom')
const home = 'https://kbp.by/rasp/timetable/view_beta_kbp/'
function parse(file) {
  const dom = new JSDOM(fs.readFileSync(file,'utf8'),{url:home, runScripts:'outside-only'})
  return dom.window.eval(fs.readFileSync('app/src/main/assets/read.js','utf8')+'\nreadSchedule()')
}
const {groups} = parse(process.argv[2])
const {weeks,groupNames,rowNumbers} = parse(process.argv[3])
assert.ok(groupNames.includes('Л-591'))
assert.equal(rowNumbers.length,2)
assert.equal(rowNumbers[0].join(','),rowNumbers[1].join(','))
assert.equal(rowNumbers[0].slice(0,8).join(','),'1,2,3,4,5,6,7,8')
if (process.argv[5]) {
  const challenge = parse(process.argv[5])
  assert.equal(challenge.weeks.length,0)
  assert.equal(Object.keys(challenge.groups).length,0)
}
assert.equal(Object.keys(groups).length,51)
assert.equal(groups['Л-591'],home+'?page=stable&cat=group&id=28')
assert.equal(weeks.length,2)
for (const w of weeks) {
  assert.equal(w.days.length,6)
  assert.equal(w.days[2].lessons.at(-1).number,'8')
  assert.equal(w.days[5].lessons.length,6)
}
assert.equal(weeks[0].title,'14 — 19 декабря')
assert.equal(weeks[1].title,'21 — 26 декабря')
assert.equal(weeks[0].original[0].length,6)
assert.equal(weeks[0].days[0].lessons.filter(l=>l.added).map(l=>l.number).join(','),'3,4,7')
assert.equal(weeks[0].days[0].lessons[2].subject,'Астрономия')
assert.equal(weeks[0].days[0].lessons[2].details,'Алексеенко И.В. · 301')
assert.equal(weeks[1].days[0].lessons.length,6)
console.log('PASS')
if (process.argv[4]) {
  fs.writeFileSync(process.argv[4]+'/groups.json',JSON.stringify(groups,null,2))
  fs.writeFileSync(process.argv[4]+'/sample28.json',JSON.stringify(weeks))
}
