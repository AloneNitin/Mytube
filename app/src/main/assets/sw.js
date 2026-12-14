'use strict';
const CACHE_NAME='klyro-shell-v2';
const SHELL=['./','./index.html','./manifest.json','./klyro-icon.svg'];
const STATIC_EXTENSIONS=/\.(?:css|js|mjs|svg|png|jpe?g|webp|gif|ico|woff2?|ttf|otf)$/i;

self.addEventListener('install',event=>{
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then(cache=>Promise.all(SHELL.map(path=>cache.add(path).catch(error=>{
        console.warn('Klyro shell asset cache skipped:',path,error);
      }))))
      .then(()=>self.skipWaiting())
  );
});

self.addEventListener('activate',event=>{
  event.waitUntil(
    caches.keys()
      .then(keys=>Promise.all(keys
        .filter(key=>key.startsWith('klyro-shell-')&&key!==CACHE_NAME)
        .map(key=>caches.delete(key))))
      .then(()=>self.clients.claim())
  );
});

self.addEventListener('fetch',event=>{
  const request=event.request;
  if(request.method!=='GET')return;
  const url=new URL(request.url);
  if(url.origin!==self.location.origin)return;

  // Navigation is network-first; only the app shell is used as an offline fallback.
  if(request.mode==='navigate'){
    event.respondWith(
      fetch(request).then(response=>{
        if(response.ok){
          const copy=response.clone();
          event.waitUntil(caches.open(CACHE_NAME).then(cache=>cache.put('./index.html',copy)));
        }
        return response;
      }).catch(()=>caches.match('./index.html').then(cached=>cached||caches.match('./')))
    );
    return;
  }

  // Cache only versioned/static front-end assets. Never cache API, auth, user,
  // Firestore-like or arbitrary dynamic GET responses in the shared shell cache.
  if(!STATIC_EXTENSIONS.test(url.pathname))return;
  event.respondWith(
    caches.match(request).then(cached=>{
      if(cached)return cached;
      return fetch(request).then(response=>{
        if(response.ok&&response.type==='basic'){
          const copy=response.clone();
          event.waitUntil(caches.open(CACHE_NAME).then(cache=>cache.put(request,copy)));
        }
        return response;
      }).catch(error=>caches.match(request).then(fallback=>{
        if(fallback)return fallback;
        throw error;
      }));
    })
  );
});
