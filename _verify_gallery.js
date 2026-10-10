const fs=require('fs'), zlib=require('zlib');
const SIG=Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]);
function chunk(t,d){const l=Buffer.alloc(4);l.writeUInt32BE(d.length);const tt=Buffer.from(t,'ascii');const c=Buffer.alloc(4);c.writeUInt32BE((zlib.crc32(Buffer.concat([tt,d]))>>>0));return Buffer.concat([l,tt,d,c]);}
function encPNG(w,h,rgba){const raw=Buffer.alloc((w*4+1)*h);for(let y=0;y<h;y++){raw[y*(w*4+1)]=0;rgba.copy(raw,y*(w*4+1)+1,y*w*4,(y+1)*w*4);}
  const ih=Buffer.alloc(13);ih.writeUInt32BE(w,0);ih.writeUInt32BE(h,4);ih[8]=8;ih[9]=6;
  return Buffer.concat([SIG,chunk('IHDR',ih),chunk('IDAT',zlib.deflateSync(raw)),chunk('IEND',Buffer.alloc(0))]);}
function decPNG(b){ // 仅处理 8bit RGBA，无隔行
  let off=8,w=0,h=0,idat=[],ct=6;
  while(off<b.length){const len=b.readUInt32BE(off);const t=b.slice(off+4,off+8).toString();
    if(t==='IHDR'){w=b.readUInt32BE(off+8);h=b.readUInt32BE(off+12);ct=b[off+17];}
    if(t==='IDAT')idat.push(b.slice(off+8,off+8+len));
    off+=12+len; if(t==='IEND')break;}
  const raw=zlib.inflateSync(Buffer.concat(idat));
  const bpp=ct===6?4:3, stride=w*bpp;
  const out=Buffer.alloc(w*h*4);
  let prev=Buffer.alloc(stride);
  for(let y=0;y<h;y++){
    const ft=raw[y*(stride+1)];
    const line=Buffer.from(raw.slice(y*(stride+1)+1,(y+1)*(stride+1)));
    for(let x=0;x<stride;x++){
      const a=x>=bpp?line[x-bpp]:0, bb=prev[x], c=x>=bpp?prev[x-bpp]:0;
      let v=line[x];
      if(ft===1)v+=a; else if(ft===2)v+=bb; else if(ft===3)v+=((a+bb)>>1);
      else if(ft===4){const p=a+bb-c,pa=Math.abs(p-a),pb=Math.abs(p-bb),pc=Math.abs(p-c); v+= (pa<=pb&&pa<=pc)?a:(pb<=pc?bb:c);}
      line[x]=v&255;
    }
    for(let x=0;x<w;x++){const s=x*bpp,d=(y*w+x)*4;
      out[d]=line[s];out[d+1]=line[s+1];out[d+2]=line[s+2];out[d+3]=bpp===4?line[s+3]:255;}
    prev=line;
  }
  return {w,h,rgba:out};
}
const dir='mod-merchant/src/main/resources/static/merchant/img/platform';
const files=fs.readdirSync(dir).filter(f=>f.endsWith('.png')).sort();
const CELL=64, COLS=8, rows=Math.ceil(files.length/COLS);
const W=COLS*CELL,H=rows*CELL;
const canvas=Buffer.alloc(W*H*4);
for(let i=0;i<W*H;i++){canvas[i*4]=250;canvas[i*4+1]=250;canvas[i*4+2]=251;canvas[i*4+3]=255;}
const info=[];
files.forEach((f,i)=>{
  const img=decPNG(fs.readFileSync(dir+'/'+f));
  // 统计非透明像素占比，判断是不是空白图
  let nz=0; for(let p=3;p<img.rgba.length;p+=4) if(img.rgba[p]>16) nz++;
  const fill=(nz/(img.w*img.h)*100).toFixed(0);
  info.push(f.replace('.png','')+' '+img.w+'x'+img.h+' fill'+fill+'%');
  const cx=(i%COLS)*CELL, cy=Math.floor(i/COLS)*CELL;
  const s=Math.min(44/img.w,44/img.h), dw=Math.round(img.w*s), dh=Math.round(img.h*s);
  const ox=cx+((CELL-dw)>>1), oy=cy+((CELL-dh)>>1);
  for(let y=0;y<dh;y++)for(let x=0;x<dw;x++){
    const sx=Math.min(img.w-1,Math.floor(x/s)), sy=Math.min(img.h-1,Math.floor(y/s));
    const si=(sy*img.w+sx)*4, di=((oy+y)*W+(ox+x))*4;
    const a=img.rgba[si+3]/255;
    canvas[di]=img.rgba[si]*a+250*(1-a);canvas[di+1]=img.rgba[si+1]*a+250*(1-a);canvas[di+2]=img.rgba[si+2]*a+251*(1-a);canvas[di+3]=255;}
});
fs.writeFileSync('_logo_gallery2.png',encPNG(W,H,canvas));
console.log('顺序:',files.map(f=>f.replace('.png','')).join(','));
console.log(info.join('\n'));
