function readSchedule(document = window.document) {
  const clean = node => node?.textContent.replace(/\s+/g,' ').trim() || ''
  const groups = {}
  for (const a of document.links) {
    const url = new URL(a.href)
    const id = url.searchParams.get('id')
    if (url.origin !== location.origin || url.searchParams.get('cat') !== 'group'
        || !clean(a) || !/^\d+$/.test(id) || a.closest('.pair')) continue
    url.search = '?page=stable&cat=group&id=' + id
    groups[clean(a)] = url.href
  }
  const weeks = []
  const rowNumbers = []
  const names = ['Пн','Вт','Ср','Чт','Пт','Сб','Вс']
  for (const table of document.querySelectorAll('table')) {
    const rows = [...table.rows]
    const slots = rows.filter(r => r.cells[0]?.matches('.number'))
    if (!slots.length) continue
    const columns = row => [...row.cells].filter(cell => !cell.matches('.number'))
    const count = columns(slots[0]).length
    if (!count || count > 7 || slots.some(r => columns(r).length !== count)) continue
    const days = names.slice(0,count).map(name => ({name,lessons:[]}))
    const markers = table.querySelector('tr.zamena')
    if (markers) days.forEach((day,i) => {
      day.published = !!markers.cells[i+1]?.querySelector('input.ch_moves')
    })
    const original = names.slice(0,count).map(() => [])
    let changed = false
    for (const row of slots) {
      columns(row).forEach((cell,i) => {
        for (const p of cell.querySelectorAll('.pair')) {
          const subject = clean(p.querySelector('.subject')) || clean(p.querySelector('.left-column a'))
          if (!subject || p.matches('.empty-pair')) continue
          const details = [...p.querySelectorAll('.teacher,.place,.extra')]
            .map(clean).filter(Boolean).join(' · ')
          const added = p.matches('.added')
          // KBP sometimes repeats the preceding week's removal flags on a
          // day with no published changes. Keep the base timetable there.
          if (days[i].published === false && added) continue
          const removed = days[i].published !== false && p.matches('.removed')
          const lesson = {number:clean(row.cells[0]),subject,details,added,room:clean(p.querySelector('.place'))}
          if (!removed) days[i].lessons.push(lesson)
          if (!added) original[i].push(lesson)
          if (added || removed) changed = true
        }
      })
    }
    const title = clean(table.parentElement.querySelector('.date')) ||
      clean(table.caption) || clean(rows[0]?.cells.length===1 ? rows[0] : null)
    rowNumbers.push(slots.map(r => clean(r.cells[0])))
    weeks.push({title,days,original:changed ? original : undefined})
  }
  const groupNames = [...new Set([...document.querySelectorAll('.pair .group')]
    .map(clean).filter(Boolean))]
  return {groups,weeks,groupNames,rowNumbers}
}
