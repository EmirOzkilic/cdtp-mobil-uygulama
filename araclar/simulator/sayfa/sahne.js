// Küçük WebGL çizici: dış kütüphane yok, internetsiz çalışır. Birim metre, Z yukarı.
const VS=`attribute vec3 p,n;attribute vec2 u;uniform mat4 M,V;uniform mat4 S;varying vec3 vn;varying vec2 vu;varying vec3 vw;
void main(){vec4 w=S*M*vec4(p,1.);vw=w.xyz;vn=mat3(M)*n;vu=u;gl_Position=V*w;}`;
const FS=`precision highp float;varying vec3 vn;varying vec2 vu;varying vec3 vw;uniform vec4 c;uniform float tex,izgara;uniform sampler2D t;
void main(){vec3 n=normalize(vn);float l=.55+.4*max(dot(n,normalize(vec3(-.35,-.45,.85))),0.)+.08*n.z;vec3 k=c.rgb;
if(tex>.5)k=texture2D(t,vu).rgb*.95;
else if(izgara>.5){vec2 g=abs(fract(vw.xy*2.+.5)-.5)/2.;float d=min(g.x,g.y);k*=mix(.93,1.,smoothstep(.001,.004,d));}
gl_FragColor=vec4(tex>.5||c.a<1.?k:k*l,c.a);}`;
export const M4={
 birim:()=>[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
 carp(a,b){const o=Array(16).fill(0);for(let i=0;i<4;i++)for(let j=0;j<4;j++)for(let k=0;k<4;k++)o[j*4+i]+=a[k*4+i]*b[j*4+k];return o},
 tasi:(x,y,z)=>[1,0,0,0,0,1,0,0,0,0,1,0,x,y,z,1],
 donY(a){const c=Math.cos(a),s=Math.sin(a);return[c,0,-s,0,0,1,0,0,s,0,c,0,0,0,0,1]},
 donZ(a){const c=Math.cos(a),s=Math.sin(a);return[c,s,0,0,-s,c,0,0,0,0,1,0,0,0,0,1]},
 // yatay görüş açısı (derece)
 mercek(fov,oran,n=.05,f=30){const x=1/Math.tan(fov*Math.PI/360),y=x*oran;return[x,0,0,0,0,y,0,0,0,0,(f+n)/(n-f),-1,0,0,2*f*n/(n-f),0]},
 bak(g,h){const nrm=v=>{const l=Math.hypot(...v);return v.map(q=>q/l)},X=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]],d=(a,b)=>a[0]*b[0]+a[1]*b[1]+a[2]*b[2];
  const z=nrm([g[0]-h[0],g[1]-h[1],g[2]-h[2]]),x=nrm(X([0,0,1],z)),y=X(z,x);return[x[0],y[0],z[0],0,x[1],y[1],z[1],0,x[2],y[2],z[2],0,-d(x,g),-d(y,g),-d(z,g),1]}
};
const G=[-.35,-.45,.85];
const GOLGE=[1,0,0,0,0,1,0,0,-G[0]/G[2],-G[1]/G[2],0,0,0,0,.0008,1];

// --- biçimler: {p:[...],n:[...],u:[...]}
const ucgen=(o,a,b,c)=>{const e=b.map((v,i)=>v-a[i]),f=c.map((v,i)=>v-a[i]);let n=[e[1]*f[2]-e[2]*f[1],e[2]*f[0]-e[0]*f[2],e[0]*f[1]-e[1]*f[0]];const l=Math.hypot(...n)||1;n=n.map(v=>v/l);o.p.push(...a,...b,...c);o.n.push(...n,...n,...n);o.u.push(0,0,0,0,0,0)};
const dort=(o,a,b,c,d)=>{ucgen(o,a,b,c);ucgen(o,a,c,d)};
export function kutu(x0,x1,y0,y1,z0,z1){const o={p:[],n:[],u:[]};dort(o,[x0,y0,z1],[x1,y0,z1],[x1,y1,z1],[x0,y1,z1]);dort(o,[x0,y1,z0],[x1,y1,z0],[x1,y0,z0],[x0,y0,z0]);dort(o,[x0,y0,z0],[x1,y0,z0],[x1,y0,z1],[x0,y0,z1]);dort(o,[x1,y1,z0],[x0,y1,z0],[x0,y1,z1],[x1,y1,z1]);dort(o,[x1,y0,z0],[x1,y1,z0],[x1,y1,z1],[x1,y0,z1]);dort(o,[x0,y1,z0],[x0,y0,z0],[x0,y0,z1],[x0,y1,z1]);return o}
// eksen: 'y' ya da 'z'
export function silindir(eksen,x,yz,r,a0,a1,N=36){const o={p:[],n:[],u:[]},P=(t,a)=>eksen==='z'?[x+r*Math.cos(t),yz+r*Math.sin(t),a]:[x+r*Math.sin(t),a,yz+r*Math.cos(t)];const O=a=>eksen==='z'?[x,yz,a]:[x,a,yz];
 for(let i=0;i<N;i++){const s=i*2*Math.PI/N,t=(i+1)*2*Math.PI/N;dort(o,P(s,a0),P(t,a0),P(t,a1),P(s,a1));ucgen(o,O(a1),P(s,a1),P(t,a1));ucgen(o,O(a0),P(t,a0),P(s,a0))}return o}
// köşeler marker sırasıyla: sol üst, sağ üst, sağ alt, sol alt
export function resim(a,b,c,d){return{p:[...a,...d,...c,...a,...c,...b],n:Array(6).fill([0,0,1]).flat(),u:[0,0,0,1,1,1,0,0,1,1,1,0]}}
export async function stl(ad){const r=await fetch('/model/'+ad);if(!r.ok)throw Error(ad+' yüklenemedi');const d=new DataView(await r.arrayBuffer()),n=d.getUint32(80,true),o={p:[],n:[],u:[]};
 for(let i=0;i<n;i++){const v=[];for(let j=0;j<3;j++)v.push([0,1,2].map(k=>d.getFloat32(96+50*i+12*j+4*k,true)/1000));ucgen(o,...v)}return o}

export class Cizici{
 constructor(cv,resimler,sakla=false){const g=this.g=cv.getContext('webgl',{antialias:true,preserveDrawingBuffer:sakla});if(!g)throw Error('WebGL açılamadı');this.cv=cv;this.b=new Map;
  const s=(t,k)=>{const h=g.createShader(t);g.shaderSource(h,k);g.compileShader(h);if(!g.getShaderParameter(h,g.COMPILE_STATUS))throw Error(g.getShaderInfoLog(h));return h};
  const p=this.pr=g.createProgram();g.attachShader(p,s(g.VERTEX_SHADER,VS));g.attachShader(p,s(g.FRAGMENT_SHADER,FS));g.linkProgram(p);g.useProgram(p);
  this.l={};for(const k of['M','V','S','c','tex','izgara'])this.l[k]=g.getUniformLocation(p,k);this.a=['p','n','u'].map(k=>g.getAttribLocation(p,k));this.a.forEach(i=>g.enableVertexAttribArray(i));g.enable(g.DEPTH_TEST);
  this.t={};for(const k in resimler){const t=this.t[k]=g.createTexture();g.bindTexture(g.TEXTURE_2D,t);g.texImage2D(g.TEXTURE_2D,0,g.RGBA,g.RGBA,g.UNSIGNED_BYTE,resimler[k]);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_S,g.CLAMP_TO_EDGE);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_T,g.CLAMP_TO_EDGE);const n=resimler[k].width;
   if((n&(n-1))===0){g.generateMipmap(g.TEXTURE_2D);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MIN_FILTER,g.LINEAR_MIPMAP_LINEAR)}else g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MIN_FILTER,g.LINEAR)}}
 bag(s){let b=this.b.get(s);if(!b){const g=this.g;b=[s.p,s.n,s.u].map(v=>{const q=g.createBuffer();g.bindBuffer(g.ARRAY_BUFFER,q);g.bufferData(g.ARRAY_BUFFER,new Float32Array(v),g.STATIC_DRAW);return q});b.n=s.p.length/3;this.b.set(s,b)}return b}
 // parçalar: {s:biçim, m:matris, c:[r,g,b], t:resim adı, golge:bool, izgara:bool}
 ciz(parca,goz,hedef,fov){const g=this.g,w=this.cv.width,h=this.cv.height;g.viewport(0,0,w,h);g.clearColor(.42,.37,.31,1);g.clear(g.COLOR_BUFFER_BIT|g.DEPTH_BUFFER_BIT);
  const V=M4.carp(M4.mercek(fov,w/h),M4.bak(goz,hedef));g.uniformMatrix4fv(this.l.V,false,V);
  const cz=(q,S,renk)=>{const b=this.bag(q.s);b.forEach((v,i)=>{g.bindBuffer(g.ARRAY_BUFFER,v);g.vertexAttribPointer(this.a[i],i===2?2:3,g.FLOAT,false,0,0)});g.uniformMatrix4fv(this.l.M,false,q.m);g.uniformMatrix4fv(this.l.S,false,S);g.uniform4fv(this.l.c,renk||[...(q.c||[1,1,1]),1]);g.uniform1f(this.l.tex,!renk&&q.t?1:0);g.uniform1f(this.l.izgara,q.izgara?1:0);if(!renk&&q.t)g.bindTexture(g.TEXTURE_2D,this.t[q.t]);g.drawArrays(g.TRIANGLES,0,b.n)};
  for(const q of parca)if(q.izgara)cz(q,M4.birim());
  for(const q of parca)if(q.golge)cz(q,GOLGE,[.55,.55,.54,.999]);
  for(const q of parca)if(!q.izgara)cz(q,M4.birim())}
}
