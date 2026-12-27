// One scene on one canvas. The app's moving picture and tools/wallpapers/render_3d.py (stills, clips) both draw through
// this, so that all of them show the same thing. The scene rests on t = 9, o = 1, no tilt: that is the still picture.
const REST=9,NONE=new THREE.Vector2();
/** Seconds of the scene when the opening is [e] (0..1) done: it slows down and stops on the still. */
const restful=e=>REST-2*(1-e)*(1-e);
/** How far things are in their place then: after three quarters of the opening, the rest is only slowing down. */
const placed=e=>Math.min(1,e/.75);
/** crop: the part of the full picture to show, x, y, w, h as shares of it. */
const stage=(canvas,design,colours,exposure,full,crop=[0,0,1,1])=>{
  const ren=new THREE.WebGLRenderer({canvas,antialias:true});
  ren.toneMapping=THREE.ACESFilmicToneMapping;ren.toneMappingExposure=exposure;ren.shadowMap.enabled=true;ren.shadowMap.type=THREE.PCFSoftShadowMap;
  const s=design.make(),[w,h]=full,[x,y,cw,ch]=crop;
  s.scene.environment=studio(ren);s.paint(colours.map(c=>new THREE.Color(c)));
  if(s.aspect)s.aspect(w/h);
  s.cam.setViewOffset(w,h,x*w,y*h,cw*w,ch*h);
  return{ren,size:(a,b)=>ren.setSize(a,b,false),ready:()=>ren.compileAsync(s.scene,s.cam),draw:(t,o,tilt=NONE)=>{s.up(t,o,tilt);ren.render(s.scene,s.cam)}}};
