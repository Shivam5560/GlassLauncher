// 3D wallpapers: real three.js scenes with meshes, lights, shadows and reflections. Each make() returns
// {scene, cam, paint(colours), up(t, o, tilt)}: t = seconds, o = 0..1 while Home opens, tilt = -1..1 both ways.
const SCENES=(()=>{
const V=(x,y,z)=>new THREE.Vector3(x,y,z),PI=Math.PI,cl=v=>Math.min(1,Math.max(0,v)),mixc=(a,b,t)=>a.clone().lerp(b,t);
const back=t=>{t=cl(t);const s=1.4;return 1+(s+1)*Math.pow(t-1,3)+s*Math.pow(t-1,2)},soft=t=>1-Math.pow(1-cl(t),3);
const bounce=t=>{t=cl(t);const n=7.5625,d=2.75;return t<1/d?n*t*t:t<2/d?n*(t-=1.5/d)*t+.75:t<2.5/d?n*(t-=2.25/d)*t+.9375:n*(t-=2.625/d)*t+.984375};
const sun=(s,x,y,z,k,r=7)=>{const l=new THREE.DirectionalLight(0xffffff,k);l.position.set(x,y,z);l.castShadow=true;l.shadow.mapSize.set(2048,2048);Object.assign(l.shadow.camera,{left:-r,right:r,top:r,bottom:-r,near:.5,far:50});l.shadow.bias=-.0006;l.shadow.normalBias=.03;l.shadow.radius=5;s.add(l,l.target);return l};
const sky=(s,k)=>{const l=new THREE.HemisphereLight(0xffffff,0x8899bb,k);s.add(l);return l};
const phys=o=>new THREE.MeshPhysicalMaterial({roughness:.4,envMapIntensity:.9,...o});

/* a flower whose five rings of petals open one after the other */
const bloom=()=>{const scene=new THREE.Scene(),cam=new THREE.PerspectiveCamera(30,.46,.1,60),all=new THREE.Group();scene.add(all);
  sun(scene,-4,6,7,2.2);sky(scene,.9);const fill=new THREE.PointLight(0xffffff,14,14);fill.position.set(.2,-.6,2.6);scene.add(fill);
  const petal=(L,W)=>{const q=new THREE.PlaneGeometry(1,1,22,40),p=q.attributes.position;for(let i=0;i<p.count;i++){const u=p.getX(i)*2,v=p.getY(i)+.5,w=W*Math.pow(Math.max(0,Math.sin(PI*(.05+.95*Math.pow(v,.85)))),.62);p.setXYZ(i,u*w,v*L,.30*L*v*v-.16*L*Math.pow(v,5)+.20*w*u*u-.05*L*Math.exp(-u*u*60)*v*(1-v))}q.computeVertexNormals();return q};
  const R=[[5,1.05,.46,64],[7,1.75,.66,49],[8,2.6,.92,35],[9,3.6,1.24,22],[10,4.9,1.65,9]].map(([n,L,W,deg],k)=>{const m=phys({side:THREE.DoubleSide,roughness:.36,sheen:.8,sheenRoughness:.4,clearcoat:.35,clearcoatRoughness:.3,iridescence:.35}),geo=petal(L,W);
    return{m,k,deg,list:Array.from({length:n},(_,i)=>{const h=new THREE.Group(),e=new THREE.Mesh(geo,m);e.castShadow=e.receiveShadow=true;h.rotation.z=(i+(k%2)*.5)/n*2*PI+k*.21;h.position.z=.16*(4-k)+.004*i;e.rotation.y=.30;h.add(e);all.add(h);return e})}});
  const core=new THREE.Mesh(new THREE.SphereGeometry(.2,32,24),phys({roughness:.3}));core.position.z=.85;all.add(core);all.position.set(.12,-.62,0);
  return{scene,cam,paint:([a,b,c,d])=>{scene.background=a.clone().multiplyScalar(.7);R.forEach(({m,k})=>{m.color.copy(mixc(mixc(b,c,.80-.13*k),d,.12));m.sheenColor=c.clone()});core.material.color.copy(c);fill.color.copy(mixc(c,d,.5))},
    up:(t,o,p)=>{R.forEach(({k,deg,list})=>{const e=back((o*1.5-k*.09)/1.05),q=86+(deg-86)*e+1.8*Math.sin(t*.9+k*.7);list.forEach((x,i)=>x.rotation.x=(q+1.2*Math.sin(t*.7+i*1.7))*PI/180)});all.rotation.z=.05*t-(1-soft(o))*.9;
      cam.position.set(p.x*1.1,p.y*1.1-.3,11);cam.lookAt(0,-.05,0)}}};

/* a floor of soft tiles that rise and fall in a wave from the dock */
const tiles=()=>{const scene=new THREE.Scene(),cam=new THREE.OrthographicCamera(-1,1,1,-1,.1,80),N=24,q=.40,r=.12,sh=new THREE.Shape();
  sh.moveTo(-q+r,-q);sh.lineTo(q-r,-q);sh.quadraticCurveTo(q,-q,q,-q+r);sh.lineTo(q,q-r);sh.quadraticCurveTo(q,q,q-r,q);sh.lineTo(-q+r,q);sh.quadraticCurveTo(-q,q,-q,q-r);sh.lineTo(-q,-q+r);sh.quadraticCurveTo(-q,-q,-q+r,-q);
  const geo=new THREE.ExtrudeGeometry(sh,{depth:3,bevelEnabled:true,bevelSize:.065,bevelThickness:.065,bevelSegments:4,curveSegments:5});geo.rotateX(-PI/2);geo.translate(0,-3,0);
  const m=phys({roughness:.42,clearcoat:.5,clearcoatRoughness:.35}),mesh=new THREE.InstancedMesh(geo,m,N*N),M=new THREE.Matrix4(),C=new THREE.Color();mesh.castShadow=mesh.receiveShadow=true;mesh.frustumCulled=false;scene.add(mesh);sun(scene,-9,11,2,3.2,14);let K;
  return{scene,cam,aspect:v=>{const h=5.6;cam.top=h;cam.bottom=-h;cam.left=-h*v;cam.right=h*v;cam.updateProjectionMatrix()},paint:k=>{K=k;scene.background=k[0].clone()},
    up:(t,o,p)=>{const e=soft(o*1.2);for(let i=0;i<N;i++)for(let j=0;j<N;j++){const x=i-N/2+.5,z=j-N/2+.5,s=Math.hypot(x-4,z-4),h=e*(.62*Math.sin(s*.62-t*1.15)+.34*Math.sin(x*.55-z*.35+t*.6))+2.2*Math.exp(-Math.pow(s-o*22,2)*.25)*(1-o),n=i*N+j;
        M.makeTranslation(x,h,z);mesh.setMatrixAt(n,M);C.copy(K[0]).lerp(K[1],cl(.62+.5*h)).lerp(K[2],cl(.10+.42*h)).lerp(K[3],.10+.08*Math.sin(x*.4+z*.6));mesh.setColorAt(n,C)}mesh.instanceMatrix.needsUpdate=true;mesh.instanceColor.needsUpdate=true;
      cam.position.set(10+p.x*2.2,13+p.y*1.6,10-p.x*2.2);cam.lookAt(0,0,0)}}};

/* long satin bands that twist through each other */
const ribbons=()=>{const scene=new THREE.Scene(),cam=new THREE.PerspectiveCamera(30,.46,.1,60),all=new THREE.Group(),S=170,W=8;scene.add(all);const rl=sun(scene,-5,5,8,2.0,8);rl.shadow.normalBias=.12;rl.shadow.bias=-.004;sky(scene,1.5);
  const back=new THREE.Mesh(new THREE.PlaneGeometry(30,30),phys({roughness:.9}));back.position.z=-3.2;back.receiveShadow=true;scene.add(back);
  const L=[[-1.5,.2,1.02,.0],[-.35,-.8,1.18,1.9],[.75,.3,1.05,3.7],[1.8,-.6,1.2,5.2]].map(([x,z,w,ph])=>{const geo=new THREE.PlaneGeometry(1,1,W,S),m=phys({side:THREE.DoubleSide,roughness:.42,clearcoat:.5,clearcoatRoughness:.3,iridescence:.3}),e=new THREE.Mesh(geo,m);e.castShadow=e.receiveShadow=true;e.frustumCulled=false;all.add(e);return{x,z,w,ph,geo,m}});all.rotation.z=-.42;
  return{scene,cam,paint:([a,b,c,d])=>{scene.background=a.clone();back.material.color.copy(mixc(b,c,.05));L.forEach((r,i)=>r.m.color.copy([mixc(b,c,.30),mixc(b,c,.62),mixc(b,d,.40),mixc(b,c,.12)][i]))},
    up:(t,o,p)=>{const e=soft(o);L.forEach((r,k)=>{const q=r.geo.attributes.position;let n=0;for(let j=0;j<=S;j++){const s=j/S,y=(.5-s)*11,f=s*4.6+r.ph+t*.32+(1-e)*3.2,cx=r.x+.62*Math.sin(s*5.2+r.ph+t*.25)+(1-e)*(k%2?5:-5),cz=r.z+.7*Math.cos(s*4.1+r.ph*1.3-t*.22),cs=Math.cos(f),sn=Math.sin(f);
        for(let i=0;i<=W;i++,n++){const w=(i/W-.5)*r.w;q.setXYZ(n,cx+w*cs,y+.1*w*sn,cz+w*sn+.10*Math.cos((i/W-.5)*PI))}}q.needsUpdate=true;r.geo.computeVertexNormals()});
      cam.position.set(p.x*1.3,p.y*1.1,12);cam.lookAt(0,0,-.4)}}};

/* satin and pearl balls that drop in and settle */
const marbles=()=>{const scene=new THREE.Scene(),cam=new THREE.PerspectiveCamera(28,.46,.1,60);sun(scene,-4,7,8,1.9,7);sky(scene,1.4);
  const wall=new THREE.Mesh(new THREE.PlaneGeometry(30,30),phys({roughness:.75}));wall.position.z=-.95;wall.receiveShadow=true;scene.add(wall);
  const N=30,rn=i=>{const v=Math.sin(i*91.7+4.1)*43758.5;return v-Math.floor(v)},B=Array.from({length:N},(_,i)=>{const r=[.62,.48,.36,.27,.2,.42][i%6]*(.85+.3*rn(i));return{r,p:V((rn(i+50)-.5)*2.6,(rn(i+99)-.5)*6.2,0)}});
  for(let n=0;n<420;n++)for(let i=0;i<N;i++){const A=B[i];for(let j=i+1;j<N;j++){const C=B[j],d=C.p.clone().sub(A.p),l=d.length()||.01,m=A.r+C.r+.035-l;if(m>0){d.multiplyScalar(m/l*.5);A.p.sub(d);C.p.add(d)}}A.p.x=Math.max(-1.55,Math.min(1.55,A.p.x));A.p.y=Math.max(-3.3,Math.min(3.3,A.p.y));A.p.z=Math.max(-.9+A.r,Math.min(.55,A.p.z*.985))}
  const T=[phys({roughness:.16,clearcoat:1,clearcoatRoughness:.08}),phys({roughness:.6,sheen:.6}),phys({roughness:.14,clearcoat:1,clearcoatRoughness:.06,iridescence:.5}),phys({roughness:.2,metalness:.15,iridescence:.7,iridescenceIOR:1.5}),phys({roughness:.32,clearcoat:.7})],geo=new THREE.SphereGeometry(1,56,40);
  B.forEach((b,i)=>{b.m=new THREE.Mesh(geo,T[(i*3+(i>>2))%5]);b.m.scale.setScalar(b.r);b.m.castShadow=b.m.receiveShadow=true;scene.add(b.m)});
  return{scene,cam,paint:([a,b,c,d])=>{scene.background=a.clone();wall.material.color.copy(mixc(b,c,.10));[b,mixc(b,c,.35),mixc(c,new THREE.Color(1,1,1),.4),mixc(c,d,.06),mixc(b,c,.65)].forEach((k,i)=>T[i].color.copy(k))},
    up:(t,o,p)=>{B.forEach((b,i)=>{const e=bounce((o*1.5-.35*rn(i+7)-.1*(b.p.y+3)/6)/1.0);b.m.position.set(b.p.x+.035*Math.sin(t*.8+i)+p.x*.16*(1+b.p.z),b.p.y+.05*Math.sin(t*.65+i*1.9)+p.y*.10*(1+b.p.z)+(1-e)*7.5,b.p.z+.05*Math.sin(t*.5+i*.7))});
      cam.position.set(p.x*.9,p.y*.7,12.6);cam.lookAt(0,0,-.3)}}};

/* a small island with a lighthouse, a boat on its way round, and moving water */
const isle=()=>{const scene=new THREE.Scene(),cam=new THREE.PerspectiveCamera(44,.46,.1,140),std=o=>new THREE.MeshStandardMaterial({roughness:.8,flatShading:true,envMapIntensity:.5,...o});
  const l=sun(scene,-9,11,3,1.7,14);sky(scene,1.3);const lamp=new THREE.PointLight(0xffd9a0,9,9);
  const wg=new THREE.PlaneGeometry(70,70,110,110);wg.rotateX(-PI/2);const w0=wg.attributes.position.array.slice(),water=new THREE.Mesh(wg,std({roughness:.8,envMapIntensity:.8}));water.receiveShadow=true;water.position.z=-14;scene.add(water);
  const G=new THREE.Group();G.position.set(.35,0,-6.2);scene.add(G);const rn=i=>{const v=Math.sin(i*41.3)*9375.5;return v-Math.floor(v)};
  const rock=(x,y,z,s,sy,m)=>{const q=new THREE.IcosahedronGeometry(1,3),p=q.attributes.position;for(let i=0;i<p.count;i++){const a=p.getX(i),b=p.getY(i),c=p.getZ(i),k=1+.16*Math.sin(a*5+x)*Math.sin(c*4.3+z)+.07*Math.sin(b*9+a*7);p.setXYZ(i,a*k,b*k,c*k)}q.computeVertexNormals();const e=new THREE.Mesh(q,m);e.position.set(x,y,z);e.scale.set(s,sy,s*.85);e.castShadow=e.receiveShadow=true;G.add(e)};
  const mg=std(),ms=std(),mk=std({color:0x1a2430}),mw=std({color:0xf3efe6,flatShading:false,roughness:.5}),mr=std({color:0xd8452e,flatShading:false,roughness:.5});
  rock(0,-.25,0,2.5,.62,ms);rock(.1,.12,-.1,2.0,.85,mg);rock(-1.1,.1,.5,1.0,.55,mg);rock(1.75,-.1,.7,.55,.5,mk);rock(-2.2,-.12,.9,.42,.35,mk);
  const lh=new THREE.Group();lh.position.set(.75,.75,-.1);G.add(lh);[0,1,2,3,4].forEach(i=>{const e=new THREE.Mesh(new THREE.CylinderGeometry(.27-.024*(i+1),.27-.024*i,.42,28),i%2?mr:mw);e.position.y=.21+i*.42;e.castShadow=true;lh.add(e)});
  const deck=new THREE.Mesh(new THREE.CylinderGeometry(.25,.25,.06,28),mk),roof=new THREE.Mesh(new THREE.ConeGeometry(.21,.24,28),mr),bulb=new THREE.Mesh(new THREE.SphereGeometry(.11,20,16),new THREE.MeshBasicMaterial({color:new THREE.Color(5,3.9,2.2)}));deck.position.y=2.13;bulb.position.y=2.29;roof.position.y=2.52;lamp.position.y=2.3;lh.add(deck,roof,bulb,lamp);
  const bm=new THREE.ShaderMaterial({transparent:true,depthWrite:false,side:THREE.DoubleSide,blending:THREE.AdditiveBlending,vertexShader:'varying float k;void main(){k=uv.y;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',fragmentShader:'varying float k;void main(){gl_FragColor=vec4(vec3(1.,.86,.6)*pow(k,2.2)*.34,1.);}'}),bg=new THREE.ConeGeometry(.75,7,28,1,true);bg.translate(0,-3.5,0);bg.rotateZ(PI/2);
  const beam=new THREE.Group();beam.position.y=2.29;[0,PI].forEach(a=>{const e=new THREE.Mesh(bg,bm);e.rotation.y=a;beam.add(e)});lh.add(beam);
  const palm=(x,y,z,h,r)=>{const k=new THREE.CatmullRomCurve3([V(0,0,0),V(.06*r,h*.5,0),V(.3*r,h,0)]),e=new THREE.Mesh(new THREE.TubeGeometry(k,12,.045,7),mk);e.castShadow=true;const g=new THREE.Group();g.position.set(x,y,z);g.add(e);const top=new THREE.Group();top.position.set(.3*r,h,0);for(let i=0;i<8;i++){const q=new THREE.PlaneGeometry(.2,.95,2,8),p=q.attributes.position;for(let j=0;j<p.count;j++){const v=p.getY(j)/.95+.5,u=p.getX(j);p.setXYZ(j,u*Math.sin(PI*(.12+.86*v)),-.55*v*v+.22*v-Math.abs(u)*.5,v*.95)}q.computeVertexNormals();const f=new THREE.Mesh(q,mp);f.rotation.y=i/8*2*PI;f.castShadow=true;top.add(f)}g.add(top);G.add(g);return top};
  const mp=std({side:THREE.DoubleSide}),tops=[palm(-.55,.85,.35,1.25,-1),palm(-1.15,.55,.65,.95,-1),palm(-.1,.9,.55,.9,1)];
  const boat=new THREE.Group(),hs=new THREE.Shape();hs.moveTo(-.5,.18);hs.lineTo(.6,.18);hs.lineTo(.36,-.14);hs.lineTo(-.4,-.14);const hull=new THREE.Mesh(new THREE.ExtrudeGeometry(hs,{depth:.26,bevelEnabled:false}),mr);hull.position.z=-.13;const ss=new THREE.Shape();ss.moveTo(0,0);ss.lineTo(0,1.15);ss.lineTo(.6,.05);const sail=new THREE.Mesh(new THREE.ShapeGeometry(ss),std({color:0xfaf5ea,side:THREE.DoubleSide,emissive:0x555555}));sail.position.set(-.08,.24,0);const sb=sail.clone();sb.scale.x=-.62;sb.position.x=-.12;[hull,sail,sb].forEach(e=>e.castShadow=true);boat.add(hull,sail,sb);scene.add(boat);
  const moon=new THREE.Mesh(new THREE.SphereGeometry(2.1,40,30),new THREE.MeshBasicMaterial({color:new THREE.Color(1.5,1.45,1.25),fog:false}));moon.position.set(-5.5,17,-55);scene.add(moon);
  const sg=new THREE.BufferGeometry();sg.setAttribute('position',new THREE.Float32BufferAttribute(Array.from({length:420*3},(_,i)=>i%3===0?(rn(i)-.5)*80:i%3===1?8+rn(i)*50:-70),3));scene.add(new THREE.Points(sg,new THREE.PointsMaterial({color:0xffffff,size:.26,transparent:true,opacity:.75,fog:false})));
  const mc=std({flatShading:false,transparent:true,opacity:.9}),clouds=[[-4,7.2,-20,1],[4.6,9.6,-24,1.25],[1,5.6,-30,.9]].map(([x,y,z,s])=>{const c=new THREE.Group();[[0,0,1],[1.1,-.1,.75],[-1.1,-.12,.7],[.45,.42,.7],[2,-.22,.45],[-1.95,-.22,.42]].forEach(([a,b,r])=>{const e=new THREE.Mesh(new THREE.SphereGeometry(r,26,18),mc);e.position.set(a,b,0);e.scale.y=.62;c.add(e)});c.position.set(x,y,z);c.scale.setScalar(s);c.userData.x=x;scene.add(c);return c});
  return{scene,cam,paint:([a,b,c,d])=>{const sky=mixc(a,b,.55);scene.background=sky;scene.fog=new THREE.Fog(sky,14,46);water.material.color.copy(mixc(b,c,.12));mg.color.copy(mixc(new THREE.Color('#3f8a5c'),b,.3));ms.color.copy(mixc(new THREE.Color('#e3c48f'),c,.25));mp.color.copy(mixc(new THREE.Color('#4fa86a'),b,.15));mc.color.copy(mixc(c,b,.25));l.color.copy(mixc(c,new THREE.Color(1,1,1),.5))},
    up:(t,o,p)=>{const q=wg.attributes.position,A=q.array;for(let i=0;i<A.length;i+=3){const x=w0[i],z=w0[i+2];A[i+1]=.13*Math.sin(x*.9+t*1.3)+.10*Math.sin(z*1.25-t*1.05+x*.4)+.06*Math.sin(x*2.3-z*1.7+t*1.9)}q.needsUpdate=true;wg.computeVertexNormals();
      beam.rotation.y=t*.62;tops.forEach((e,i)=>e.rotation.z=.06*Math.sin(t*1.2+i));const w=t*.16+.9;boat.position.set(-.6+Math.cos(w)*3.4,.06+.07*Math.sin(t*1.3),-13.5+Math.sin(w)*2.6);boat.rotation.set(.05*Math.sin(t*1.1),-w-PI/2,.05*Math.sin(t*1.5));clouds.forEach((c,i)=>c.position.x=c.userData.x+Math.sin(t*.05+i)*2.2);
      const e=soft(o);cam.position.set(p.x*1.2+(1-e)*4,5.1+p.y*.7+(1-e)*5,7.4+(1-e)*6);cam.lookAt(p.x*.2,1.0,-6.2)}}};

return[
 {id:'bloom',name:'Bloom',tint:'Blue',make:bloom,say:'A flower opens when you come Home, ring by ring.'},
 {id:'tiles',name:'Rising tiles',tint:'Graphite',make:tiles,say:'A wave starts at the dock and runs through the floor.'},
 {id:'ribbons',name:'Ribbons',tint:'Blue',make:ribbons,say:'Satin bands swing in and twist slowly.'},
 {id:'marbles',name:'Marbles',tint:'Sage',make:marbles,say:'Pearl and satin balls drop in, bounce and settle.'},
 {id:'isle',name:'Night island',tint:'Blue',make:isle,say:'A lighthouse turns, a boat circles, the water moves.'}];
})();
/* what the shiny surfaces reflect: a dark room with soft lamps */
const studio=ren=>{const s=new THREE.Scene(),lampM=k=>new THREE.MeshBasicMaterial({color:new THREE.Color(k,k,k*1.05),side:THREE.DoubleSide});s.add(new THREE.Mesh(new THREE.SphereGeometry(20,24,16),new THREE.MeshBasicMaterial({color:0x2a313d,side:THREE.BackSide})));
  [[0,11,3,9,5,7],[-11,3,4,3,11,6],[10,-2,6,3,7,2.6],[2,-9,6,8,2,1.4]].forEach(([x,y,z,w,h,k])=>{const e=new THREE.Mesh(new THREE.PlaneGeometry(w,h),lampM(k));e.position.set(x,y,z);e.lookAt(0,0,0);s.add(e)});const g=new THREE.PMREMGenerator(ren),t=g.fromScene(s,.035).texture;g.dispose();return t};
