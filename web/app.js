const $ = selector => document.querySelector(selector)
const categories = ['Watch','Read','Try','Visit','Other','Study','Entertainment']
const cues = [
    /\b(imdb|netflix|youtube|youtu|film|movie|series|season|trailer|película|temporada)\b/i,
    /\b(article|book|medium|substack|read|wikipedia|libro|leer)\b/i,
    /\b(recipe|recipes|tutorial|diy|receta|recetas)\b/i,
    /\b(maps|restaurant|hotel|travel|visit|viaje|restaurante)\b/i
]
function guess(text) {
    if (/\b(study|studying|courses?|lectures?|flashcards|coursera|udemy|khanacademy|edx|estudiar|cursos?|apuntes|lección|lecciones)\b/i.test(text)) return 5
    const hits = cues.map(re => re.test(text))
    if (/\b(entertainment|music|spotify|concert|concerts|videogame|videojuego|entretenimiento|música|concierto)\b/i.test(text)) return hits.some(Boolean) ? 4 : 6
    return hits.filter(Boolean).length === 1 ? hits.indexOf(true) : 4
}
function link(text) {
    return text.match(/https?:\/\/[^\s<>"]+/i)?.[0].replace(/[.,!?)]+$/, '') || ''
}
function local(date = new Date()) {
    return new Date(date - date.getTimezoneOffset()*60000).toISOString().slice(0,16)
}
function later(days) {
    const date = new Date()
    date.setDate(date.getDate()+days)
    date.setHours(19,0,0,0)
    return local(date)
}

if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js')
const db = await new Promise((resolve,reject) => {
    const open = indexedDB.open('loop',1)
    open.onupgradeneeded = () => open.result.createObjectStore('items',{keyPath:'id'})
    open.onsuccess = () => resolve(open.result)
    open.onerror = () => reject(open.error)
})
function records(changes = [], stale = () => false) {
    return new Promise((resolve,reject) => {
        const tx = db.transaction('items',changes.length ? 'readwrite' : 'readonly')
        const store = tx.objectStore('items')
        const read = store.getAll()
        read.onsuccess = () => {
            if (stale()) { tx.abort(); return }
            const map = new Map(read.result.map(x => [x.id,x]))
            for (const x of changes) {
                const current = map.get(x.id)
                if (current?.deleted || (!x.deleted && current?.updated >= x.updated)) continue
                store.put(x)
                map.set(x.id,x)
            }
            tx.oncomplete = () => resolve([...map.values()])
        }
        tx.onabort = () => reject(tx.error)
    })
}
let items = await records(), tab = 0, editing, syncing = false, retry = false
const channel = new BroadcastChannel('loop')
channel.onmessage = async () => { items = await records(); render() }
async function save(item, isNew=false) {
    const updated = Math.max(Date.now(),(item.updated || 0)+1)
    try {
        items = await records([{...item,updated}])
    } catch {
        alert('Could not save. Check available browser storage.')
        return
    }
    $('#editor').close()
    channel.postMessage('changed')
    render()
    if (isNew) {
        $('#saved').hidden = false
        $('#saved span').textContent = 'Saved “'+item.title+'”'
        $('#viewSaved').onclick = () => {
            $('#search').value = $('#category').value = ''
            document.querySelectorAll('nav button')[1].click()
            const row = document.getElementById(item.id)
            if (row) {
                row.tabIndex = -1
                row.focus()
            }
        }
    }
    sync()
}

localStorage.removeItem('loopKey')
let identity = ''
function displayAccount(name) {
    identity = name
    $('#identity').textContent = name ? 'Signed in as '+name : 'Sign in to sync'
    $('#username').value = name
    $('#username').readOnly = !!name
    $('#password').autocomplete = 'current-password'
    $('#newPassword').disabled = !name
    $('#change').hidden = !name
    $('#disconnect').hidden = !name && !localStorage.pendingLogout
    $('#submit').textContent = name ? 'Change password' : 'Sign in and merge'
    $('#password').value = $('#newPassword').value = ''
}
function invalidate() {
    localStorage.loopGeneration = crypto.randomUUID()
    displayAccount('')
    $('#sync').textContent = 'Connect'
}
async function account(op,fields) {
    const response = await fetch('/auth/'+op,{
        method:fields?'POST':'GET',credentials:'same-origin',redirect:'error',cache:'no-store',
        headers:{'X-Loop':'web','Content-Type':'application/json'},
        body:JSON.stringify(fields),signal:AbortSignal.timeout(15000)})
    if (!response.ok) throw Error(response.status)
    return response.json()
}
async function finishLogout() {
    if (!localStorage.pendingLogout) return
    await account('logout',{})
    localStorage.removeItem('pendingLogout')
    displayAccount('')
}
function sync() {
    if (syncing) { retry = true; return }
    syncing = true
    navigator.locks.request('loop-account',synchronize).finally(() => {
        syncing = false
        if (retry) { retry = false; sync() }
    })
}
async function synchronize() {
    const generation = localStorage.loopGeneration
    const stale = () => generation !== localStorage.loopGeneration || localStorage.pendingLogout
    async function request(path,method,body) {
        if (stale()) throw Error('Disconnected')
        const response = await fetch(path,{method,body,redirect:'error',credentials:'same-origin',
            headers:{'X-Loop':'web'},signal:AbortSignal.timeout(30000)})
        if (method === 'HEAD' && response.status === 404) return null
        if (!response.ok) throw Error(response.status)
        return response
    }
    try {
        await finishLogout()
        if (stale()) return
        const {username} = await account('session')
        if (stale()) return
        if (identity !== username) displayAccount(username)
        $('#sync').textContent = 'Syncing…'
        const snapshot = await records()
        const blobs = new Map()
        for (const x of snapshot) if (x.image) {
            blobs.set(x.image,x.blob)
            if (!await request('/images/'+x.image,'HEAD')) {
                await request('/images/'+x.image,'PUT',x.blob)
            }
        }
        const body = JSON.stringify(snapshot,(key,value) => key === 'blob' ? undefined : value)
        const remote = await (await request('/sync','POST',body)).json()
        for (const x of remote) if (x.image) {
            x.blob = blobs.get(x.image) || await (await request('/images/'+x.image,'GET')).blob()
        }
        if (stale()) return
        items = await records(remote,stale)
        if (stale()) return
        render()
        $('#sync').textContent = '✓ Synced'
    } catch (error) {
        if (generation !== localStorage.loopGeneration) return
        if (['401','403'].includes(error.message)) {
            const expired = !!identity
            if (expired) displayAccount('')
            $('#sync').textContent = expired ? 'Sign in again' : 'Connect'
        } else $('#sync').textContent = localStorage.pendingLogout ? 'Sign out pending' : 'Offline · retry'
    }
}
$('code').textContent = location.origin
displayAccount('')
$('#sync').onclick = () => {
    $('#message').textContent = localStorage.pendingLogout ? 'Sign out pending until online' : ''
    $('#connection').showModal()
}
$('#connection').onclose = () => { $('#password').value = $('#newPassword').value = '' }
$('#pair').onsubmit = async event => {
    event.preventDefault()
    const changing = !!identity
    if (!confirm(changing ? 'Change password and sign out every device?' :
        'Merge all local items and screenshots with this private library?')) return
    const fields = {password:$('#password').value}
    if (changing) fields.newPassword = $('#newPassword').value
    else fields.username = $('#username').value
    $('#submit').disabled = true
    $('#message').textContent = 'Please wait…'
    const generation = localStorage.loopGeneration
    try {
        await navigator.locks.request('loop-account',async () => {
            await finishLogout()
            if (generation !== localStorage.loopGeneration) return
            const result = await account(changing?'password':'login',fields)
            if (generation !== localStorage.loopGeneration) return
            invalidate()
            displayAccount(result.username || '')
            if (changing) $('#message').textContent = 'Password changed. Sign in again.'
            else $('#connection').close()
            sync()
        })
    } catch (error) {
        $('#message').textContent = error.message === '429' ? 'Try again in one minute.' :
            ['400','401','403'].includes(error.message) ? 'Check your username and password.' : 'Cannot reach Loop.'
    } finally { $('#submit').disabled = false }
}
$('#disconnect').onclick = () => {
    localStorage.pendingLogout = '1'
    invalidate()
    $('#connection').close()
    sync()
}
window.addEventListener('storage',event => {
    if (event.key === 'loopGeneration') { displayAccount(''); sync() }
})
window.ononline = sync
document.onvisibilitychange = () => { if (!document.hidden) { render(); sync() } }
setInterval(() => { if (!document.hidden && !document.querySelector('dialog[open]')) sync() },60000)

function element(parent,tag,text,cls='') {
    const node = document.createElement(tag)
    node.textContent = text
    node.className = cls
    parent.append(node)
    return node
}
const previews = new Map()
const loading = new Set()
const retryAfter = new Map()
let previewQueue = Promise.resolve()
function instagramKey(text) {
    const match = link(text || '').match(/^https?:\/\/(?:(?:www|m)\.)?instagram\.com\/(?:[\w.]+\/)?(p|reels?|tv)\/([\w-]{1,64})\/?(?:[?#].*)?$/i)
    return match ? match[1].toLowerCase().replace('reels','reel')+'/'+match[2] : ''
}
function genericTitle(title) {
    return !title || /^(?:(?:www|m)\.)?instagram(?:\.com)?$/i.test(title)
}
function displayTitle(x) {
    return genericTitle(x.title) && previews.get(instagramKey(x.text))?.title || x.title
}
function requestPreview(key) {
    if (!key || previews.has(key) || loading.has(key) || retryAfter.get(key)>Date.now()) return
    loading.add(key)
    previewQueue = previewQueue.then(async () => {
        const path = '/preview/'+key
        const cache = await window.caches?.open('instagram-v1').catch(() => null)
        let response = await cache?.match(path)
        if (!response && identity && !localStorage.pendingLogout) {
            retryAfter.set(key,Date.now()+300000)
            response = await fetch('/preview',{method:'POST',body:key,headers:{'X-Loop':'web'},
                redirect:'error',signal:AbortSignal.timeout(12000)})
            if (!response.ok) return
        }
        if (!response) return
        const data = await response.clone().json()
        if (!data.title && !data.image) return
        if (data.image) {
            await cache?.put(path,response).catch(() => {})
            const bytes = Uint8Array.from(atob(data.image),c => c.charCodeAt(0))
            data.image = new Blob([bytes],{type:'image/jpeg'})
        }
        previews.set(key,data)
        render()
        if ($('#editor').open && instagramKey($('#source').value)===key) editorPreview()
    }).catch(() => {}).finally(() => loading.delete(key))
}
let suggested = ''
function editorPreview() {
    if (editing.blob || editing.image) return
    const key = instagramKey($('#source').value)
    const preview = previews.get(key)
    const image = $('#preview')
    URL.revokeObjectURL(image.src)
    image.hidden = !preview?.image
    if (preview?.image) image.src = URL.createObjectURL(preview.image)
    const title = $('#title')
    if ((key || suggested) && (title.value===suggested || genericTitle(title.value))) {
        suggested = preview?.title || editing.title || ''
        title.value = suggested
    }
    requestPreview(key)
}
const urls = []
function card(x,hero) {
    const row = element($('#list'),'article','',hero ? 'hero' : '')
    row.id = x.id
    const title = displayTitle(x)
    const url = link(x.text)
    const host = url && URL.canParse(url) ? new URL(url).hostname.replace(/^www\./,'') : ''
    const source = x.blob ? 'Screenshot' : instagramKey(x.text) ? 'Instagram' : host || 'Note'
    const summary = element(row,'div','','card-body')
    const artwork = element(summary,host ? 'a' : 'button','','artwork')
    artwork.ariaLabel = (host ? 'Open ' : 'Edit ')+title
    if (host) {
        artwork.href = url
        artwork.target = '_blank'
        artwork.rel = 'noopener noreferrer'
    } else artwork.onclick = () => edit(x)
    const cover = x.blob || previews.get(instagramKey(x.text))?.image
    if (cover) {
        const image = element(artwork,'img','')
        image.alt = ''
        image.src = URL.createObjectURL(cover)
        urls.push(image.src)
    } else {
        const svg = document.createElementNS('http://www.w3.org/2000/svg','svg')
        svg.setAttribute('viewBox','0 0 100 120')
        svg.setAttribute('preserveAspectRatio','xMidYMid slice')
        const use = document.createElementNS(svg.namespaceURI,'use')
        use.setAttribute('href','#cover-'+x.cat)
        svg.append(use)
        artwork.append(svg)
    }
    const info = element(summary,'div','','card-info')
    const byline = element(info,'div','','byline')
    element(byline,'small',categories[x.cat],'c'+x.cat)
    element(byline,'span',source)
    element(info,'h3',title)
    const due = new Date(x.due)
    const day = x.due.slice(0,10)
    const date = day===local().slice(0,10) ? 'Today' : day===later(1).slice(0,10) ? 'Tomorrow' :
        due.toLocaleDateString(undefined,{day:'numeric',month:'short',year:due.getFullYear()===new Date().getFullYear()?undefined:'numeric'})
    const time = due.toLocaleTimeString(undefined,{hour:'numeric',minute:'2-digit'})
    if (!x.done) element(info,'time',date+' · '+time,'review').dateTime = x.due
    if (x.created && tab) element(info,'time','Added '+new Date(x.created).toLocaleDateString(undefined,{dateStyle:'medium'}))
    const caption = (x.text || '').replace(url,'').trim()
    if (caption && caption!==title) element(row,'p',caption.slice(0,180))
    if (x.note) element(row,'p',x.note,'intent')
    const actions = element(row,'footer','')
    element(actions,'button','Delete','delete').onclick = () => confirmDelete(x)
    element(actions,'button','Edit').onclick = () => edit(x)
    const snooze = element(actions,'select','')
    snooze.ariaLabel = x.done ? 'Reopen' : 'Snooze'
    for (const [label,days] of [[snooze.ariaLabel,0],['Tomorrow',1],['In three days',3],['In a week',7]])
        snooze.add(new Option(label,days))
    snooze.onchange = () => {
        if (+snooze.value) save({...x,done:false,due:later(+snooze.value)})
    }
    if (!x.done) element(actions,'button','Done','done').onclick = () => save({...x,done:true})
}
function render() {
    for (const x of items) if (!x.deleted && !x.image) requestPreview(instagramKey(x.text))
    urls.splice(0).forEach(url => URL.revokeObjectURL(url))
    $('#list').replaceChildren()
    $('#filters').hidden = !tab
    const today = local().slice(0,10)
    const rows = items.filter(x => !x.deleted && !!x.done === (tab===2) && (!tab ||
        ((!$('#category').value || x.cat === +$('#category').value) &&
        [displayTitle(x),x.title,x.text,x.note].join(' ').toLowerCase().includes($('#search').value.toLowerCase()))))
    const order = $('#sort').value
    rows.sort((a,b) => !tab || order==='review' ? a.due.localeCompare(b.due) :
        order==='oldest' ? a.created-b.created : b.created-a.created)
    const count = rows.filter(x => x.due.slice(0,10)<=today).length
    $('#summary').textContent = tab ? rows.length+' items' :
        new Date().toLocaleDateString('en-GB',{weekday:'long',day:'numeric',month:'long'})+' · '+count+' to review'
    for (const [i,x] of rows.entries()) {
        if (!tab && i===count) element($('#list'),'h2',count ? 'Up next' : 'All caught up · Up next')
        if (!tab && i===1 && count>1) element($('#list'),'h2','Also today')
        card(x,!tab && !i && count>0)
        if (!tab && i===count) break
    }
    if (!rows.length) {
        const empty = element($('#list'),'article','')
        empty.id = 'empty'
        element(empty,'h2',tab ? 'No matching items' : 'Save something for later')
        element(empty,'p',tab ? 'Try another search or category.' : 'Add a link, note or screenshot and choose a day to revisit it.')
        if (!tab) element(empty,'button','＋ Save your first item','done').onclick = () => edit()
    }
}
document.querySelectorAll('nav button').forEach((button,index) => button.onclick = () => {
    $('#saved').hidden = true
    tab = index
    $('h1').textContent = button.textContent
    document.querySelectorAll('nav button').forEach(b => b.ariaPressed = String(b===button))
    render()
})
$('#filters').oninput = render
categories.forEach((name,i) => {
    for (const id of ['#cat','#category']) $(id).add(new Option(name,i))
})
function edit(x={}) {
    $('#saved').hidden = true
    editing = x
    $('#details').reset()
    $('#editor h2').textContent = x.id ? 'Item details' : 'Save to Loop'
    $('#editor .primary').textContent = x.id ? 'Save changes' : 'Save item'
    $('#remove').hidden = !x.id
    $('#upload').hidden = !!x.id
    $('#source').readOnly = !!x.id
    $('#source').value = x.text || ''
    $('#cat').value = x.cat ?? guess((x.text || '')+' '+(x.title || ''))
    $('#source').oninput = () => $('#cat').value = guess($('#source').value)
    $('#cat').onchange = () => $('#source').oninput = null
    $('#title').value = x.title || ''
    $('#note').value = x.note || ''
    $('#due').value = x.due || later(1)
    $('#schedule').hidden = !!x.done
    $('#preview').hidden = !x.blob
    if (x.blob) $('#preview').src = URL.createObjectURL(x.blob)
    suggested = ''
    editorPreview()
    $('#editor').showModal()
}
$('#source').addEventListener('input',editorPreview)
$('#editor').onclose = () => URL.revokeObjectURL($('#preview').src)
$('#add').onclick = () => edit()
document.querySelectorAll('.close').forEach(button => button.onclick = () => button.closest('dialog').close())
function confirmDelete(x) {
    if (confirm('Delete this item on all synced devices?')) save({id:x.id,updated:x.updated,deleted:true})
}
$('#remove').onclick = () => confirmDelete(editing)
$('#details').onsubmit = event => {
    event.preventDefault()
    const text = $('#source').value.trim(), file = $('#photo').files[0], due = $('#due').value
    if (!text && !file && !editing.image) return alert('Add a link, note or screenshot.')
    if (file && (!file.type.startsWith('image/') || file.size>33554432 || !file.size)) return alert('Choose an image up to 32 MB.')
    if (due!==editing.due && due<=local()) return alert('Choose a future review time.')
    const url = link(text)
    const duplicate = url && items.find(x => !x.deleted && link(x.text)===url)
    if (!editing.id && duplicate && !confirm('Already saved as '+duplicate.title+'. Save another?')) return
    const title = $('#title').value.trim() || text.replace(url,'').trim().split('\n')[0].slice(0,90) ||
        (url && URL.canParse(url) && new URL(url).hostname) || 'Screenshot · '+local().slice(0,10)
    const x = {id:'item-'+crypto.randomUUID(),created:Date.now(),...editing,
        title,text,due,cat:+$('#cat').value,note:$('#note').value}
    if (file) { x.image = crypto.randomUUID()+'.img'; x.blob = file }
    save(x,!editing.id)
}
render()
sync()
const params = new URLSearchParams(location.search)
if (params.has('text') || params.has('url') || params.has('title')) {
    history.replaceState(null,'','/')
    edit({title:params.get('title'),text:[params.get('text'),params.get('url')].filter(Boolean).join('\n') || params.get('title')})
}

$('#backup').onclick = async () => {
    const rows = await records()
    for (const x of rows) if (x.image) {
        x.blob = await new Promise((resolve,reject) => {
            const reader = new FileReader()
            reader.onload = () => resolve(reader.result)
            reader.onerror = reject
            reader.readAsDataURL(x.blob)
        })
    }
    const a = document.createElement('a')
    a.download = 'loop-private.json'
    a.href = URL.createObjectURL(new Blob([JSON.stringify({version:1,rows})],{type:'application/json'}))
    a.click()
    setTimeout(() => URL.revokeObjectURL(a.href),60000)
}

$('#restore').onchange = async event => {
    const file = event.target.files[0]
    event.target.value = ''
    if (!file || !confirm('Merge this private backup, including deletions, into Loop?')) return
    try {
        const {version,rows} = JSON.parse(await file.text())
        if (version !== 1 || !Array.isArray(rows)) throw Error()
        for (const x of rows) {
            if (!/^item-[a-f0-9-]{36}$/.test(x.id) || !Number.isSafeInteger(x.updated)) throw Error()
            if (x.deleted === true) continue
            if (![x.title,x.note,x.text,x.due].every(v => typeof v === 'string') ||
                !Number.isInteger(x.cat) || !categories[x.cat]) throw Error()
            if (x.image) {
                if (!/^[a-f0-9-]{36}\.img$/.test(x.image) || !/^data:image\/[^;,]+;base64,/.test(x.blob)) throw Error()
                const bytes = Uint8Array.from(atob(x.blob.split(',')[1]), c => c.charCodeAt(0))
                x.blob = new Blob([bytes],{type:x.blob.slice(5,x.blob.indexOf(';'))})
            } else delete x.blob
        }
        items = await records(rows)
        $('#connection').close()
        channel.postMessage('changed')
        render()
        sync()
    } catch {
        alert('Could not import this Loop backup.')
    }
}
