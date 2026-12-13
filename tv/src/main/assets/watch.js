(() => {
  if (window.ktWatching) return;
  window.ktWatching = true;
  const notify = state => {
    if (window === top) console.info('kt:' + state);
    else parent.postMessage('kt:' + state, '*');
  };
  window.addEventListener('message', event => {
    if (!['kt:playing','kt:failed'].includes(event.data)) return;
    const nested = Array.from(document.querySelectorAll('iframe')).find(el =>
      el.contentWindow === event.source && el.clientWidth >= innerWidth * .7 &&
      el.clientHeight >= innerHeight * .6);
    if (nested) notify(event.data.slice(3));
  });
  const seen = new WeakSet();
  let video, lastTime = -1, lastMove = Date.now(), reported = false;
  function fail() {
    if (reported) return;
    reported = true;
    notify('failed');
  }
  function started(element) {
    if (!(element instanceof HTMLVideoElement)) return;
    video = element;
    lastMove = Date.now();
    if (!seen.has(video)) {
      seen.add(video);
      video.defaultMuted = false;
      video.muted = false;
      if (!video.volume) video.volume = 1;
    }
    notify('playing');
  }
  document.addEventListener('playing', event => started(event.target), true);
  for (const v of document.querySelectorAll('video')) {
    if (!v.paused && v.readyState >= 2) started(v);
  }
  document.addEventListener('timeupdate', event => {
    const v=event.target;
    if (v instanceof HTMLVideoElement && v!==video && !v.paused && v.currentTime>0) started(v);
  }, true);
  document.addEventListener('error', event => {
    const v = event.target;
    if (v instanceof HTMLVideoElement) setTimeout(() => {
      if (v.isConnected && v.error && (!video || v === video)) fail();
    }, 700);
  }, true);
  setInterval(() => {
    if (reported) return;
    if (video && video.currentTime !== lastTime) {
      lastTime = video.currentTime;
      lastMove = Date.now();
      return;
    }
    if (document.body && /stream is down or unreachable|error.{0,16}102630|stream down/i.test(document.body.innerText)) return fail();
    if (!video) return;
    if (video.ended || video.error || !video.isConnected) return fail();
    if (video.paused) lastMove = Date.now();
    if (Date.now() - lastMove > 14000) fail();
  }, 1000);
})();
