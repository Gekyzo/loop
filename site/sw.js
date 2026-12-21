const cache = 'loop-0d26bc68bda1d2176dda3268f726d5e5dfc22536'
const files = ['/', '/app.js', '/style.css', '/app.webmanifest', '/loop192.png', '/loop512.png']
self.oninstall = event => event.waitUntil(caches.open(cache).then(store => store.addAll(files)))
self.onactivate = event => event.waitUntil(caches.keys().then(keys =>
    Promise.all(keys.filter(k => k.startsWith('loop-') && k !== cache).map(k => caches.delete(k)))))
self.onfetch = event => {
    const url = new URL(event.request.url)
    if (url.origin === location.origin && files.includes(url.pathname) && event.request.method === 'GET')
        event.respondWith(caches.match(url.pathname).then(hit => hit || fetch(event.request)))
}
