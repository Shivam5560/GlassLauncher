// The moving picture behind Home (ui/home/MovingWallpaper.kt). Glass calls arrive, run, halt and lean; the page answers
// with one word on the console: ready, rest (the opening is over, the still is shown) or lost. An error ends it for good.
const OPENING=4,say=w=>console.log('glass3d '+w);
let one,timer=0,raf=0,last=0,e=1,late=false,keep=false,T=REST,pace=0;
const tilt=new THREE.Vector2(),aim=new THREE.Vector2(),part=new THREE.Vector2();
const halt=()=>{clearTimeout(timer);cancelAnimationFrame(raf);timer=raf=0};
// The wait keeps a 120 Hz screen from asking for every frame: 60 a second while opening, 30 afterwards.
const next=()=>{timer=setTimeout(()=>{raf=requestAnimationFrame(step)},e<1?9:26)};
const step=now=>{const dt=Math.min(.1,Math.max(0,now-last)/1000);last=now;tilt.lerp(aim,.04);
  if(e<1){e=Math.min(1,e+dt/OPENING);one.draw(restful(e),late?1:placed(e),part.copy(tilt).multiplyScalar(1-e));
    if(e===1){T=REST;pace=0;tilt.set(0,0);say('rest')}}
  else{pace=Math.min(1,pace+dt/2);T+=dt*pace;one.draw(T,1,tilt)}
  if(e<1||keep)next();else halt()};
/** Home has come to the front. A late picture leaves out the entrance: Home has been showing the still for a while. */
const arrive=l=>{halt();late=l;e=0;tilt.set(0,0);one.draw(restful(0),l?1:0)};
const run=k=>{keep=k;if((e<1||keep)&&!timer&&!raf){last=performance.now();raf=requestAnimationFrame(step)}};
const lean=(x,y)=>aim.set(x,y);
addEventListener('visibilitychange',()=>{if(document.hidden)halt()});
(async()=>{try{
  const q=new URLSearchParams(location.hash.slice(1)),index=await(await fetch('index.json')).json(),d=index.designs.find(x=>x.scene===q.get('scene')),c=document.querySelector('canvas');
  c.addEventListener('webglcontextlost',()=>{halt();say('lost')});
  one=stage(c,SCENES.find(x=>x.id===d.scene),index.tints[q.get('tint')]||[],d.exposure[q.get('tint')],[index.width,index.height],q.get('crop').split(',').map(Number));
  one.size(...q.get('size').split(',').map(Number));
  await one.ready();one.draw(REST,1);say('ready');
}catch(x){console.error('glass3d '+x)}})();
