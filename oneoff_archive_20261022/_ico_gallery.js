const fs=require('fs'), zlib=require('zlib');
const PNG=Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]);
function crc32(b){ return (zlib.crc32? zlib.crc32(b):0)>>>0; }
function chunk(type,data){ const l=Buffer.alloc(4); l.writeUInt32BE(data.length); const t=Buffer.from(type,'ascii');
  const c=Buffer.alloc(4); c.writeUInt32BE(crc32(Buffer.concat([t,data]))); return Buffer.concat([l,t,data,c]); }
function encPNG(w,h,rgba){ const raw=Buffer.alloc((w*4+1)*h);
  for(let y=0;y<h;y++){ raw[y*(w*4+1)]=0; rgba.copy(raw,y*(w*4+1)+1,y*w*4,(y+1)*w*4); }
  const ihdr=Buffer.alloc(13); ihdr.writeUInt32BE(w,0); ihdr.writeUInt32BE(h,4); ihdr[8]=8; ihdr[9]=6;
  return Buffer.concat([Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]),chunk('IHDR',ihdr),chunk('IDAT',zlib.deflateSync(raw)),chunk('IEND',Buffer.alloc(0))]); }
function icoToRgba(b){
  if(b.length<22) return null;
  if(b.readUInt16LE(0)!==0 || b.readUInt16LE(2)!==1) return 'NOTICO';
  const cnt=b.readUInt16LE(4); let best=null;
  for(let i=0;i<cnt;i++){ const o=6+i*16; if(o+16>b.length) break;
    const w=b[o]===0?256:b[o]; const L=b.readUInt32LE(o+8); const O=b.readUInt32LE(o+12);
    if(O+L<=b.length && (!best||w>best.w)) best={w,L,O}; }
  if(!best) return null;
  let data=b.slice(best.O,best.O+best.L);
  if(data.slice(0,8).equals(PNG)) return null;
  const bs=data.readUInt32LE(0); if(bs!==40) return null;
  const bw=data.readInt32LE(4), bh=data.readInt32LE(8), bpp=data.readUInt16LE(14);
  const h=Math.abs(bh), w=bw, px=bs;
  const out=Buffer.alloc(w*h*4);
  if(bpp===32){ const stride=w*4;
    for(let y=0;y<h;y++){ const src=px+(h-1-y)*stride;
      for(let x=0;x<w;x++){ const o=src+x*4,d=(y*w+x)*4;
        out[d]=data[o+2];out[d+1]=data[o+1];out[d+2]=data[o];out[d+3]=data[o+3]; } } return {w,h,rgba:out}; }
  if(bpp===24){ const stride=Math.ceil(w*3/4)*4;
    for(let y=0;y<h;y++){ const src=px+(h-1-y)*stride;
      for(let x=0;x<w;x++){ const o=src+x*3,d=(y*w+x)*4;
        out[d]=data[o+2];out[d+1]=data[o+1];out[d+2]=data[o];out[d+3]=255; } } return {w,h,rgba:out}; }
  return null;
}
const names=fs.readdirSync('_logos').filter(f=>f.endsWith('.ico')).map(f=>f.replace('.ico','')).sort();
const CELL=56, COLS=8, rows=Math.ceil(names.length/COLS);
const W=COLS*CELL, H=rows*CELL;
const canvas=Buffer.alloc(W*H*4);
for(let i=0;i<W*H;i++){ canvas[i*4]=246;canvas[i*4+1]=246;canvas[i*4+2]=247;canvas[i*4+3]=255; }
const got=[];
names.forEach((n,i)=>{
  const b=fs.readFileSync('_logos/'+n+'.ico'); const r=icoToRgba(b);
  if(r==='NOTICO'){ got.push(n+':NOT_ICO'); return; }
  if(!r){ got.push(n+':PARSE_FAIL'); return; }
  got.push(n+':'+r.w+'px');
  const cx=(i%COLS)*CELL, cy=Math.floor(i/COLS)*CELL;
  const s=Math.min(40/r.w,40/r.h), dw=Math.round(r.w*s), dh=Math.round(r.h*s);
  const ox=cx+((CELL-dw)>>1), oy=cy+((CELL-dh)>>1);
  for(let y=0;y<dh;y++) for(let x=0;x<dw;x++){
    const sx=Math.floor(x/s), sy=Math.floor(y/s); const si=(sy*r.w+sx)*4;
    const di=((oy+y)*W+(ox+x))*4;
    const a=r.rgba[si+3]/255;
    canvas[di]=r.rgba[si]*a+246*(1-a); canvas[di+1]=r.rgba[si+1]*a+246*(1-a); canvas[di+2]=r.rgba[si+2]*a+247*(1-a); canvas[di+3]=255; }
});
fs.writeFileSync('_logo_gallery.png', encPNG(W,H,canvas));
console.log('顺序('+names.length+'):', names.join(','));
console.log(got.join(' '));
