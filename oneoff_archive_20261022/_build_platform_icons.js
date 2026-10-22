const fs=require('fs'), zlib=require('zlib');
const OUT='mod-merchant/src/main/resources/static/merchant/img/platform';
fs.mkdirSync(OUT,{recursive:true});
const SIG=Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]);
function chunk(t,d){const l=Buffer.alloc(4);l.writeUInt32BE(d.length);const tt=Buffer.from(t,'ascii');const c=Buffer.alloc(4);c.writeUInt32BE((zlib.crc32(Buffer.concat([tt,d]))>>>0));return Buffer.concat([l,tt,d,c]);}
function png(w,h,rgba){const raw=Buffer.alloc((w*4+1)*h);for(let y=0;y<h;y++){raw[y*(w*4+1)]=0;rgba.copy(raw,y*(w*4+1)+1,y*w*4,(y+1)*w*4);}
  const ih=Buffer.alloc(13);ih.writeUInt32BE(w,0);ih.writeUInt32BE(h,4);ih[8]=8;ih[9]=6;
  return Buffer.concat([SIG,chunk('IHDR',ih),chunk('IDAT',zlib.deflateSync(raw)),chunk('IEND',Buffer.alloc(0))]);}
// 修正版：以 ICO 目录项声明的 W/H 为准（BIH 的 height 含 AND mask，是双倍，不能用）
function parse(b){
  if(b.length<22||b.readUInt16LE(0)!==0||b.readUInt16LE(2)!==1) return null;
  const cnt=b.readUInt16LE(4); let best=null;
  for(let i=0;i<cnt;i++){
    const o=6+i*16; if(o+16>b.length) break;
    const w=b[o]===0?256:b[o], h=b[o+1]===0?256:b[o+1];
    const L=b.readUInt32LE(o+8), O=b.readUInt32LE(o+12);
    if(O+L>b.length) continue;
    if(!best || w>best.w) best={w,h,L,O};
  }
  if(!best) return null;
  const d=b.slice(best.O,best.O+best.L);
  if(d.slice(0,8).equals(SIG)) return {kind:'png',buf:d,src:best.w+'x'+best.h};
  const bs=d.readUInt32LE(0); if(bs!==40) return null;
  const bw=d.readInt32LE(4), bpp=d.readUInt16LE(14);
  const w=bw, h=best.h;                       // ← 用目录项高度
  const need = bs + (bpp===32? w*h*4 : Math.ceil(w*3/4)*4*h);
  if(need > d.length) return null;
  const out=Buffer.alloc(w*h*4);
  if(bpp===32){const st=w*4;for(let y=0;y<h;y++){const s=bs+(h-1-y)*st;for(let x=0;x<w;x++){const o=s+x*4,q=(y*w+x)*4;out[q]=d[o+2];out[q+1]=d[o+1];out[q+2]=d[o];out[q+3]=d[o+3];}}}
  else if(bpp===24){const st=Math.ceil(w*3/4)*4;for(let y=0;y<h;y++){const s=bs+(h-1-y)*st;for(let x=0;x<w;x++){const o=s+x*3,q=(y*w+x)*4;out[q]=d[o+2];out[q+1]=d[o+1];out[q+2]=d[o];out[q+3]=255;}}}
  else return null;
  let anyA=false;for(let i=3;i<out.length;i+=4){if(out[i]>8){anyA=true;break;}}
  if(!anyA)for(let i=3;i<out.length;i+=4)out[i]=255;
  return {kind:'bmp',w,h,rgba:out,src:best.w+'x'+best.h};
}
const done=[],skip=[];
for(const f of fs.readdirSync('_logos').filter(x=>x.endsWith('.ico'))){
  const key=f.replace('.ico','');
  const r=parse(fs.readFileSync('_logos/'+f));
  if(!r){skip.push(key);continue;}
  if(r.kind==='png'){fs.writeFileSync(OUT+'/'+key+'.png',r.buf);done.push(key+'(png '+r.src+')');}
  else{fs.writeFileSync(OUT+'/'+key+'.png',png(r.w,r.h,r.rgba));done.push(key+'('+r.w+'x'+r.h+')');}
}
console.log('生成 '+done.length+':\n  '+done.join('\n  '));
console.log('跳过 '+skip.length+': '+(skip.join(' ')||'无'));
