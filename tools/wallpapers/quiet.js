// The "Quiet light" wallpapers, still pictures for dark icons; only render_3d.py draws them. Each design is one GLSL function pic(p): p.x runs from -0.5 to 0.5, p.y from about -1.09 (bottom) to 1.09 (top).
// a = deepest colour, b = main colour, c = light, d = accent, all in linear light. uT = time (always REST), uP = tilt (none), uG = exposure, set by measure().
const WALL_HEAD=`precision highp float;uniform vec2 uR,uP;uniform float uT,uG;uniform vec3 a,b,c,d;
float hash(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float s=0.,k=.5;for(int i=0;i<5;i++){s+=k*noise(p);p=mat2(1.6,1.2,-1.2,1.6)*p+3.1;k*=.5;}return s;}
float star(vec2 p,float n,float k){vec2 q=p*n,i=floor(q);float h=hash(i);vec2 o=vec2(hash(i+7.),hash(i+13.))*.6+.2;return step(k,h)*smoothstep(.16,.02,length(q-i-o))*(.35+.65*hash(i+3.));}
`;
const WALL_MAIN=`
void main(){vec2 p=(gl_FragCoord.xy-.5*uR)/uR.x;vec3 k=max(pic(p),0.)*uG;k=1.-exp(-1.25*k);k=pow(k,vec3(1./2.2));k+=(hash(gl_FragCoord.xy+.5)-.5)/170.;gl_FragColor=vec4(k,1.);}`;
const WALLS=[
{id:'petals',name:'Folded light',tint:'Blue',say:'Sheets of coloured glass fan out from the dock.',src:`
vec3 pic(vec2 p){
  vec3 k=mix(a,b*.75,smoothstep(-.6,1.2,p.y-p.x*.5));
  k+=c*.16*exp(-3.*length(p-vec2(-.35,.95)));
  for(int i=0;i<7;i++){float f=float(i);
    float th=1.60+f*.215+.035*sin(uT*.7+f*.9);
    vec2 o=vec2(.62,-1.22)-uP*(.015+.008*f),r=p-o,u=vec2(cos(th),sin(th));
    float l=dot(u,r),e=(.2*sin(l*1.55+f*.55+.25*sin(uT*.5))-.1)*smoothstep(0.,1.3,l);
    float s=-(u.x*r.y-u.y*r.x)+e;
    k*=1.-.42*exp(-max(s,0.)*9.);
    float w=exp(min(s,0.)*2.3),g=.5+.5*sin(f*1.9+1.);
    vec3 h=mix(a*1.2,mix(b*1.1,mix(c,d,.45*g),w*w*w*.42),.30+.70*w);
    h+=c*.5*exp(-abs(s)*95.)*smoothstep(.1,1.,l)+c*.13*exp(-abs(s+.035)*42.);
    k=mix(k,h,smoothstep(.0016,-.0016,s)*.94);}
  return k;}`},
{id:'silk',name:'Silk',tint:'Graphite',say:'Large soft folds, lit from the upper left.',src:`
float H(vec2 p){p=mat2(.82,.57,-.57,.82)*p*1.25+uP*.1;p+=.3*vec2(sin(p.y*1.9+uT*.32),cos(p.x*1.5-uT*.26));
  float w=sin(p.x*3.3+1.5*sin(p.y*1.2+.6)+uT*.22);float v=sin(p.x*7.5+2.2*sin(p.y*1.5+1.)+p.y*1.7);
  return .30*w+.075*v+.16*noise(p*1.6+4.)+.018*sin(p.x*17.+3.*sin(p.y*2.+uT*.2));}
vec3 pic(vec2 p){float e=.003,h=H(p);vec2 g=vec2(H(p+vec2(e,0))-h,H(p+vec2(0,e))-h)/e;
  vec3 n=normalize(vec3(-g*.75,1.)),l=normalize(vec3(-.55,.62,.56)),m=normalize(vec3(.8,-.3,.5)),v=vec3(0,0,1);
  float D=max(dot(n,l),0.),S=pow(max(dot(n,normalize(l+v)),0.),36.),F=pow(1.-n.z,2.2),R=max(dot(n,m),0.);
  vec3 k=mix(a*.7,b*1.15,D*D*(.55+.45*smoothstep(-.4,.4,h)));
  k+=c*.42*pow(D,5.)+c*.35*S+d*.22*R*R*F*2.+b*.35*F;
  return k*(.75+.35*smoothstep(-1.1,.9,p.y));}`},
{id:'drops',name:'Liquid drops',tint:'Graphite',say:'Clear drops bend the light behind them, like the island.',src:`
vec3 bg(vec2 q){vec3 k=mix(a,b*.8,smoothstep(-1.2,1.1,q.y+q.x*.7));k+=c*.5*exp(-5.*dot(q-vec2(-.35,.62),q-vec2(-.35,.62)));k+=mix(b,d,.65)*.9*exp(-6.*dot(q-vec2(.45,-.35),q-vec2(.45,-.35)));
  k+=b*.5*exp(-7.*dot(q-vec2(-.4,-.85),q-vec2(-.4,-.85)));return k;}
float sm(float x,float y,float r){float h=max(r-abs(x-y),0.)/r;return min(x,y)-h*h*r*.25;}
float M(vec3 p){float t=uT*.55;vec2 w=uP*.05;
  float s=length(p-vec3(.30+.02*sin(t)+w.x,.70+.03*cos(t*.8)+w.y,0))-.27;
  s=sm(s,length(p-vec3(.02+.05*sin(t*.9+1.),.47+.03*sin(t),.05))-.12,.2);
  s=sm(s,length(p-vec3(-.36,-.12+.04*sin(t*.7+2.),0))-.21,.12);
  s=sm(s,length(p-vec3(-.14+.03*cos(t),-.34,.04))-.085,.17);
  s=sm(s,length(p-vec3(.34-w.x,-.73+.03*cos(t*.6),0))-.30,.12);
  s=sm(s,length(p-vec3(-.02,-.93+.03*sin(t*.8+.5),.02))-.13,.22);return s;}
vec3 pic(vec2 p){vec3 k=bg(p);float sh=M(vec3(p+vec2(-.03,.075),0));k*=1.-.42*smoothstep(.14,-.1,sh);
  vec3 q=vec3(p,.9);float s;for(int i=0;i<44;i++){s=M(q);q.z-=s*.9;if(s<.0006||q.z<-.6)break;}
  float edge=smoothstep(.004,0.,M(vec3(p,0.)));
  if(q.z>-.6){vec2 e=vec2(.002,0);vec3 n=normalize(vec3(M(q+e.xyy)-M(q-e.xyy),M(q+e.yxy)-M(q-e.yxy),M(q+e.yyx)-M(q-e.yyx)));
    float F=pow(1.-clamp(n.z,0.,1.),2.6),z=.72*pow(1.-clamp(n.z,0.,1.),.85);
    vec3 r=vec3(bg(p-n.xy*z*.94).r,bg(p-n.xy*z).g,bg(p-n.xy*z*1.06).b);
    vec3 l=normalize(vec3(-.5,.75,.6));
    r=r*(1.06-.25*F)+c*.55*F*smoothstep(-.5,.9,n.y-n.x*.4)+c*.3*F*smoothstep(.2,-1.,n.y)+vec3(1.4)*pow(max(dot(n,normalize(l+vec3(0,0,1))),0.),240.)+c*.16*pow(max(dot(n,normalize(l+vec3(0,0,1))),0.),14.);
    k=mix(k,r,max(edge,.0));}
  return k;}`},
{id:'reed',name:'Reeded glass',tint:'Sage',say:'Slow colour behind ribbed glass; calm under icons.',src:`
vec3 F(vec2 q){float t=uT*.4;q+=uP*.06;vec3 k=mix(a,b*.62,smoothstep(-1.2,1.1,q.y));
  k=mix(k,mix(b,c,.5)*.9,.85*exp(-5.5*dot(q-vec2(.22+.12*sin(t),.62),q-vec2(.22+.12*sin(t),.62))));
  k=mix(k,b*1.5,.95*exp(-4.5*dot(q-vec2(-.28,-.02+.1*cos(t*.8)),q-vec2(-.28,-.02+.1*cos(t*.8)))));
  k=mix(k,d*.75,.62*exp(-9.*dot(q-vec2(.34-.1*cos(t*.7),-.42),q-vec2(.34-.1*cos(t*.7),-.42))));
  k=mix(k,b*1.3,.5*exp(-6.*dot(q-vec2(-.1+.1*sin(t*.6),-1.),q-vec2(-.1+.1*sin(t*.6),-1.))));return k;}
vec3 pic(vec2 p){float n=11.,u=p.x*n+.5,i=floor(u),f=fract(u)-.5;
  vec2 q=vec2((i)/n-f*.62,p.y+.05*sin(i*1.7)+.05*f);
  vec3 k=F(q);k=mix(k,F(q+vec2(.06*f,.03)),.5);
  float z=sqrt(max(0.,1.-3.6*f*f));k*=.62+.5*z;
  k+=c*.13*smoothstep(.36,.47,f)*smoothstep(.5,.47,f)*2.+c*.05*smoothstep(-.1,-.34,f)*smoothstep(-.5,-.4,f);
  k*=1.-.45*smoothstep(.45,.5,abs(f));return k;}`},
{id:'dunes',name:'Night dunes',tint:'Blue',say:'Ridges of sand under a low moon, sky left free.',src:`
float ridge(float x){float s=abs(sin(x));return 1.-pow(s,.8);}
float T(vec2 q){q.x+=.75*sin(q.y*.42+.6)+.2*sin(q.y*1.1);float h=.62*ridge(q.x*.42+q.y*.27+.5);h+=.22*ridge(q.x*.9-q.y*.35+1.9+.3*sin(q.y*.6));h+=.05*noise(q*1.6);return h;}
vec3 sky(vec2 p){float y=p.y-.2;vec3 k=mix(mix(b,d,.40)*.66,a*1.1,smoothstep(-.05,.85,y));k+=c*.05*exp(-max(y,0.)*7.);vec2 m=p-vec2(.27,.50)-uP*.01;float r=length(m);k+=c*.30*exp(-r*7.)+c*1.05*smoothstep(.052,.049,r);
  k+=c*.9*(star(p,34.,.95)+.6*star(p+3.,61.,.965))*smoothstep(.25,.9,p.y);return k;}
vec3 pic(vec2 p){vec3 ro=vec3(uP.x*.15+uT*.02,1.28,uT*.045),rd=normalize(vec3(p.x+uP.x*.02,p.y-.2,1.45));
  vec3 S=sky(p);if(rd.y>.12)return S;float t=.2,h=1.;bool ok=false;
  for(int i=0;i<110;i++){vec3 q=ro+rd*t;h=q.y-T(q.xz);if(h<.0012*t){ok=true;break;}if(t>34.)break;t+=h*.52+.002*t;}
  if(!ok)return S;vec3 q=ro+rd*t;float e=.004+.0022*t;
  vec3 n=normalize(vec3(T(q.xz-vec2(e,0))-T(q.xz+vec2(e,0)),2.*e,T(q.xz-vec2(0,e))-T(q.xz+vec2(0,e))));
  float w=q.x*30.+q.z*12.+4.*noise(q.xz*1.7);n=normalize(n+vec3(.11,0,.045)*cos(w)*exp(-t*.42));
  vec3 l=normalize(vec3(.62,.34,.55));float D=max(dot(n,l),0.),B=.5+.5*n.y;
  vec3 k=mix(a*.55,b*.55,B*.55)+b*1.0*D+c*.62*pow(D,3.);k*=.94+.12*hash(floor(q.xz*260.));
  return mix(k,sky(vec2(p.x,.215)),1.-exp(-t*t*.0042));}`},
{id:'planet',name:'Planet edge',tint:'Blue',say:'The lit edge of a planet, seen from space.',src:`
vec3 pic(vec2 p){vec2 o=vec2(.22,-1.02)+uP*.012;float R=1.02;vec2 q=p-o;float r=length(q);vec3 l=normalize(vec3(-.55,.78,.28));
  vec3 k=a*.10*(1.+p.y);k+=vec3(.75,.85,1.)*(star(p,30.,.93)+.6*star(p+5.,64.,.955));
  float side=smoothstep(-.35,1.,dot(q/r,l.xy));
  if(r>R){float h=r-R;k+=(b*1.5*exp(-h*13.)+c*1.5*exp(-h*60.))*side;return k;}
  float z=sqrt(R*R-r*r);vec3 n=vec3(q,z)/R;float D=max(dot(n,l),0.);
  vec2 m=vec2(atan(n.x,n.z)+uT*.03,asin(n.y))*3.2;float f=fbm(m+vec2(fbm(m*1.3+2.),fbm(m*1.1+7.))*1.3),cl=smoothstep(.46,.75,f),ld=smoothstep(.52,.6,fbm(m*.8+20.));
  vec3 w=mix(mix(a*1.2,b*.75,.55),mix(b,d,.3)*.7,ld*.55);w=mix(w,c*.95+.05,cl*.8);k=w*(D*1.25+.012);
  float F=pow(1.-n.z,3.);k+=(b*1.3*F+c*.9*pow(F,3.))*side;return k;}`}];
/** The same as stage() in stage.js, for one of these. */
const flat=(canvas,design,colours)=>{
  const ren=new THREE.WebGLRenderer({canvas,antialias:true}),lin=h=>new THREE.Vector3(...[1,3,5].map(i=>(parseInt(h.slice(i,i+2),16)/255)**2.2)),v=x=>({value:x});
  const u={uR:v(new THREE.Vector2()),uP:v(new THREE.Vector2()),uT:v(REST),uG:v(1),...Object.fromEntries([...'abcd'].map((k,i)=>[k,v(lin(colours[i]))]))};
  const scene=new THREE.Scene(),mesh=new THREE.Mesh(new THREE.PlaneGeometry(2,2),new THREE.ShaderMaterial({depthTest:false,vertexShader:'void main(){gl_Position=vec4(position.xy,0.,1.);}',fragmentShader:WALL_HEAD+design.src+WALL_MAIN,uniforms:u}));
  mesh.frustumCulled=false;scene.add(mesh);
  return{ren,size:(a,b)=>{ren.setSize(a,b,false);u.uR.value.set(a,b)},draw:()=>{u.uG.value=ren.toneMappingExposure;ren.render(scene,new THREE.Camera())}}};
