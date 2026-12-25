// Original pixel art for the Blacklight interface. Regenerate with node tools/build_ui_materials.mjs.
// The atlas is baked offline. No procedural geometry, random sampling or image decoding during gameplay.
import fs from "node:fs";
import { deflateSync } from "node:zlib";
import { fileURLToPath } from "node:url";

const W=512, H=512, out=process.argv[2] ?? fileURLToPath(new URL("../src/main/resources/assets/blacklight/textures/gui/strain.png",import.meta.url));
const pixels=Buffer.alloc(W*H*4);
let seed=1815993;
const rand=()=>((seed=(1664525*seed+1013904223)>>>0)>>>8)/16777216;
const pick=a=>a[Math.floor(rand()*a.length)];
let area=[0,0,W,H];
function px(x,y,col,alpha=255){
    x=Math.round(x); y=Math.round(y);
    if(x<area[0]||y<area[1]||x>=area[2]||y>=area[3])return;
    const i=(x+y*W)*4;
    pixels[i]=col>>>16;pixels[i+1]=col>>>8;pixels[i+2]=col;pixels[i+3]=alpha;
}
function rect(x,y,w,h,col,a){
    for(let j=0;j<h;j++)for(let i=0;i<w;i++)px(x+i,y+j,col,a);
}
function line(x0,y0,x1,y1,col,weight=1,alpha=255){
    const steps=Math.max(1,Math.ceil(Math.max(Math.abs(x1-x0),Math.abs(y1-y0))));
    for(let i=0;i<=steps;i++)rect(x0+(x1-x0)*i/steps,y0+(y1-y0)*i/steps,weight,weight,col,alpha);
}
function bezier(points,t){
    let [a,b,c,d]=points, v=1-t;
    return [0,1].map(i=>v*v*v*a[i]+3*v*v*t*b[i]+3*v*t*t*c[i]+t*t*t*d[i]);
}
const deep=[0x100e15,0x170f17,0x2b1721,0x49202b,0x63212b,0x8e3033,0xcd4943,0xff8862,0xffcf9c];
const amber=[0x131117,0x211a1c,0x362722,0x4b3227,0x61402b,0x846039,0xb4814b,0xe7bb78,0xf9db9e];
function fibre(p,r0,r1,lit=0,palette=deep,alpha=255){
    let last=p[0];
    for(let j=0;j<=390;j++){
        let t=j/390,[x,y]=bezier(p,t),dx=x-last[0],dy=y-last[1],mag=Math.hypot(dx,dy);
        if(!mag)continue;
        last=[x,y];dx/=mag;dy/=mag;
        const radius=(r0*(1-t)+r1*t)*(1+.11*Math.sin(19*t)+.05*Math.cos(34*t));
        let shade=Math.floor(1.2*Math.sin(10*t)+.8*Math.cos(25*t));
        for(let k=-Math.ceil(radius);k<=Math.ceil(radius);k+=.48){
            let h=k/(radius+.001);
            let index=0;
            if(Math.abs(h)<1)index=(h<-.65?3:h<-.35?5:h<.1?3:h<.6?2:1)+lit+shade;
            else if(radius<1&&k===0)index=3+lit;
            if(Math.abs(h)<.82&&rand()<.095)index+=pick([-1,1]);
            px(x-dy*k,y+dx*k,palette[Math.max(0,Math.min(index,8))],alpha);
        }
    }
}
// Black tissue stretched over an angled crimson core, with individual illuminated sinews.
area=[0,0,256,96];
for(let j=0;j<85;j++){
    let y=rand()*138-20;
    fibre([[rand()*112-54,y],[90,rand()*128],[168,rand()*130-32],[266,rand()*106-5]],.5,rand()*4+1,-3,deep,140);
}
for(const side of [-1,1]){
    for(let j=0;j<19;j++){
        const far=side*(16+44*rand());
        fibre([[-25,48+far],[93,48-far*.37],[155,48+1.4*far],[272,48+side*(rand()*69-35)]],.2,rand()*8+1,-2+Math.round(rand()*1.6));
    }
}
for(let j=0;j<8;j++){
    const side=j%2?1:-1;
    fibre([[195,43],[229,48+side*25],[242,9*rand()+48+side*33],[258,50+side*55]],2+rand()*2,.35,j<6?0:1);
}
for(const side of [-1,1]){
    for(const right of [-1,1]){
        const a=right*side;
        fibre([[196-right*4,47+side*28],[196+right*45,47+side*25],[196+right*27,47-side*4],[196+right*92,47-side*50]],4,1,0);
        fibre([[196+right*4,47+side*24],[196+right*19,47+side*3],[196+right*36,47+side*9],[196+right*67,47+side*17]],2,.15,1);
        fibre([[196+right*3,47+side*30],[196+right*25,47+side*30],[196+right*27,47-side*15],[196+right*49,47-side*12]],2,.25,-1);
        for(let j=0;j<13;j++){
            const x=196+right*(24+50*rand()), y=47+side*(15+34*rand());
            line(x,y,x+right*rand()*3,y-side*rand()*3,pick(deep.slice(3,7)));
        }
    }
}
function nucleus(cx,cy,r,bright){
    for(let y=-r;y<=r;y++)for(let x=-r;x<=r;x++){
        const d=(Math.abs(x)*1.28+Math.abs(y)*.89)/r;
        if(d>=1)continue;
        const shine=(.6*x+.8*y)/r;
        let n=d>.92?1:d>.84?(shine<0?6:3):d>.72?2:d>.64?0:d>.52?4:d>.43?6:d>.36?3:d>.27?5:7;
        px(cx+x,cy+y,deep[Math.min(8,Math.max(0,n+bright+(shine<-.3?1:0)))]);
    }
}
nucleus(196,47,23,0);
for(let y=0;y<96;y++)for(let x=0;x<256;x++){
    const i=(y*W+x)*4+3;
    pixels[i]=Math.round(pixels[i]*Math.min(1,(x/176)**1.65, y/14,(95-y)/14));
}
// Thin HUD plates. Left side stays quiet for text at small GUI scales.
function plate(y,h,base,palette,intensity){
    area=[0,y,256,y+h];
    rect(0,y,256,h,base);
    for(let j=1;j<h;j+=2)rect(0,y+j,256,1,base+0x020202);
    for(let x=19;x<255;x+=16){
        line(x,y+h,x+h,y,base+0x030303);
    }
    if(intensity>0){
        for(let i=0;i<17;i++){
            const edge=i%2 ? y-4 : y+h+4;
            fibre([[64+rand()*90,edge],[175,y+rand()*56-10],[208,y+rand()*28],[256,y+rand()*62-14]],.15,1+rand()*5,-3,palette);
        }
        for(let i=0;i<4;i++){
            fibre([[100+rand()*70,y+h+1],[180,y+rand()*28],[204,y+rand()*34],[257,y-7+rand()*33]],.2,.7,-1,palette);
        }
        for(let yy=y;yy<y+h;yy++)for(let x=0;x<256;x++){
            const i=(yy*W+x)*4;
            const w=Math.min(1,Math.max(0,(x-76)/163))*intensity;
            for(let b=0;b<3;b++)pixels[i+b]=Math.round(((base>>>(16-b*8))&255)*(1-w)+pixels[i+b]*w);
        }
    }
}
plate(96,32,0x52212d,deep,.94);
plate(128,32,0x20212a,deep,0);
plate(160,32,0x281822,deep,.93);
plate(224,32,0x322826,amber,.84);
// Four-fold angular crown used by both wheels. Centre stays transparent.
area=[320,0,512,192];
function polar(cx,cy,d,t){return [cx+d*Math.cos(t),cy+d*Math.sin(t)];}
function arc(cx,cy,start,end,r,col,w=1,a=255){
    let prev=polar(cx,cy,r,start);
    let steps=Math.ceil((end-start)*r*1.7);
    for(let j=1;j<=steps;j++){
        let next=polar(cx,cy,r,start+(end-start)*j/steps);
        line(...prev,...next,col,w,a);
        prev=next;
    }
}
for(let i=0;i<4;i++){
    const s=i*Math.PI/2,cx=415.5,cy=95.5;
    for(let j=0;j<12;j++){
        const d=82+rand()*10;
        fibre([polar(cx,cy,76,s-.25),polar(cx,cy,d+6,s+.32),polar(cx,cy,d+6,s+.41),polar(cx,cy,77,s+1.19)],2,.2,-2,deep,220);
    }
    arc(cx,cy,s+.04,s+1.535,85,0x130e14,2);
    arc(cx,cy,s+.08,s+1.5,85,0x987278);
    arc(cx,cy,s+.52,s+.95,88,0xd3524d);
    arc(cx,cy,s+.93,s+1.35,91,0x341924,2);
    for(let j=0;j<24;j++){
        const t=s+j*Math.PI/48;
        line(...polar(cx,cy,86,t),...polar(cx,cy,j%6?87:91,t),j%6?0x856667:0xeaac85);
    }
    for(const v of [-1,1]){
        line(...polar(cx,cy,93,s),...polar(cx,cy,87,s+.06*v),0x100e15,2);
        line(...polar(cx,cy,94,s),...polar(cx,cy,88,s+.063*v),0xed6254);
    }
}
// Emblems. A paired set of separated hooks frames the core.
const ivory=0xffebcf, coral=0xff715d, rust=0xb83838;
for(let j=0;j<3;j++){
    const x=288,y=32+j*64;
    area=[256,j*64,320,j*64+64];
    for(let s of [-1,1]){
        for(let k of [-1,1]){
            fibre([[x+24*s,y+20*k],[x+32*s,y-6*k],[x+11*s,y+3*k],[x+3*s,y-30*k]],1,3,j===1?-1:1,j===1?amber:deep);
            fibre([[x+29*s,y+29*k],[x+5*s,y+17*k],[x+11*s,y+8*k],[x+14*s,y+3*k]],.3,2,1,j===1?amber:deep);
            line(x+19*s,y+2*k,x+10*s,y+16*k,j===1?0xc5915b:rust,2);
            line(x+17*s,y+3*k,x+11*s,y+12*k,j===1?ivory:coral);
        }
    }
    if(j!==1)nucleus(x,y,j===2?21:18,j===2?1:0);
    else for(let i=0;i<3;i++){
        for(let s of [-1,1]){
            line(x-12,y+9-i*10,x,y+16-i*10,0x8d5a41,2);
            line(x+12,y+9-i*10,x,y+16-i*10,0xffd59e,2);
            line(x,y-12-i*2,x+12*s,y-5-i*2,0xe7a363);
        }
    }
}
area=[256,224,512,256];
for(let i=0;i<14;i++){
    const side=i%2===0?1:-1;
    fibre([[256,240+side*rand()*13],[340,240-side*rand()*16],[419,240+side*rand()*19],[512,240+side*rand()*14]],.15,rand()*1.8,-1);
}
for(let i=256;i<512;i++)for(let j=224;j<256;j++){
    let k=(i+j*W)*4+3;
    pixels[k]=Math.round(pixels[k]*Math.min(1,(i-256)/72,(511-i)/31));
}
// Hand-authored 16 px glyphs. Points in hex, two digits per vertex.
// An exclamation mark selects the second ink, plus draws a two-pixel wide line.
const icons=[
 "26 32 62 73 93 a2 d2 e6 e9 dA aa 9b 7b 6a 3a 2a 26/35 65/44 46/b5 c5/a6 a6/!4c 4e 6d/!ac ae 8d", // controls
 "36 72 b2 85 95 5a 64/!26 16/!17 47/24 54/!8b 6d ad dc e9 d8/69 88 ac be ee", // movement
 "1d 4a 6b 3e 1d/4a 31 55 72 76 e1 c6 aa 6b/!48 a4/!99 cc/!ac dd", // weapon
 "16 45 32 64 81 94 d2 b6 f8 a9 dd 9b 7f 6b 2d 49 16/!+76 86 88 78", // combat
 "81 d3 da 8e 3a 33 81/!84 b5 b9 8b/!84 8b/55 59 69", // shield
 "61 93 b4 d8 bB 8d 4d 2a 27 44 61/!44 77 99 8b/!77 a5/!78 5a", // cell
 "33 53 77 9a cd eA e6 d3 b3 96 78 5b 4d 2a 33/!82 84/!88 8d/!75 95", // organs
 "31 5a ab cE/!ce b7 61 31/32 82/44 b4/75 96/68 88/4b 9b/3d cd/!b2 86 5a 3e", // evolution
 "2c 2e 1e 18 38 3e 2e/65 85 8e 6e 65/b2 d2 de be b2/!14 33 45 82", // statistics
 "62 92 94 b5 d4 e6 c8 c9 eb bc 9c 9e 6e 6c 4b 2c 1a 39 37 15 34 55 64 62/!76 96 a8 99 79 68 76", // settings
 "23 62 84 a2 e3 ec ab 8d 6b 2c 23/!84 8d/46 66/a6 c6/49 69/a9 c9", // manual
 "3c 79 7e ea/!27 32 53 75 85 b2 d3 e7 c9 ba 8c 39 27/57 69 77/99 b8 c6", // morphology
 "26 33 61 93 bd e4 e8 c8 ad 3d 38 18 24 42/!54 77 a4/!77 7d/99 aa", // coat
 "55 35 25 28 5a 65 73 92 c2 d6 da 9e 6e 49/!77 a7 ba 9c 7b 78", // biomass
 "28 83 d8 8c 28/!2b 8f db/!25 81 d5/68 88", // ep
 "22 62 75 a5 b2 e2 e6 8d 26 22/!18 58 75 9a a8 f8", // vitals
 "3e 32 de 30/!22 a2 84/64 81 a3/55 76 9a 7c/!25 53", // leap
 "63 81 a3 85 63/!26 66/!18 48/1b 4b/46 66 99 88 69 6b 4d 2d/86 a8 d8 e6/69 a9 cc cd", // sprint
 "d1 de/!c2 c4/!ca cd/28 59 47 73 a5 a8 78 79 ab ac 8e/!23 21 51/!21 55", // wall
 "13 34 55 87 b4 e3 cf 9b 88 6b 4e 25 13/!36 67 78/!b6 98/!88 8c", // glide
 "24 84 b7 8a 2a/!5d bD f7 b1 51/26 56/18 78", // dash
 "81 93 94 c4 e2 e6 d9 bc 8e 5c 39 26 22 54 74 73 81/!46 69 88 a9 c6/!88 8c", // flight
 "16 33 55 82 a5 d4 e6 8e 16/!64 97 c4/!66 99 7c", // active
 "47 44 62 92 b4 b7/37 c7 ce 3e 37/!79 89 8c", // locked
 "+29 6c d4/!2a 6e d6", // learned
 "81 5b d5 2a 9f 8c b9/!86 a6 b8 99 79 68 86", // search
 "81 a5 e6 b9 bc 8b 5d 59 26 65 81/!76 97 79", // favorite
 "21 91 c4 ce 2e 21/!43 83 86 46 43/!5c 59 99 9c", // save
 "52 d8 5e 52/!75 a8 7a 75", // play
 "+42 4c/!+a2 ac", // pause
 "22 b2 e5 87 3b 1e/!b2 95 66 2b/22 2b 1e", // wing
 "82 8b/!8d 8e/24 42 b2 d4 dB bD 4D 2b 24" // alert
];
for(let index=0;index<icons.length;index++)for(let state=0;state<2;state++){
    const x=index*16,y=192+state*16;
    area=[x,y,x+16,y+16];
    for(let s of icons[index].split('/')){
        const c=s.includes('!')?(state?0xff8b66:0xc16862):(state?ivory:0xc1bec1);
        const w=s.includes('+')?2:1;
        const v=s.replace(/[!+]/g,'').split(' ').map(pair=>[x+parseInt(pair[0],16),y+parseInt(pair[1],16)]);
        for(let i=1;i<v.length;i++)line(...v[i-1],...v[i],c,w);
    }
}
// Two in-world horizons: an eclipsed skyline and the quiet sky before activation.
for(let variant=0;variant<2;variant++){
    const left=variant*256, top=256;
    area=[left,top,left+256,top+64];
    const palette=variant
        ?[0x0d1119,0x131c29,0x19293b,0x22394e,0x2c5068,0x416b84,0x5b909f,0x82bbc0,0xffda9a]
        :[0x100d16,0x201323,0x341929,0x572331,0x87313a,0xb44a46,0xe16b54,0xffab6e,0xffdda3];
    const cx=variant?left+164:left+108,cy=top+23;
    for(let y=0;y<64;y++)for(let x=0;x<256;x++){
        const d=Math.hypot(x+left-cx,y+top-cy);
        let tint=1+y*.064+Math.max(0,2.8-d*.052);
        if((x+y)%2===0&&rand()<.32)tint+=.25;
        px(left+x,top+y,palette[Math.min(6,Math.floor(tint))]);
    }
    for(let i=0;i<49;i++){
        const x=left+256*rand(),y=top+32*rand();
        px(x,y,pick([palette[3],palette[4],palette[5],palette[6]]));
    }
    for(let i=0;i<35;i++){
        let x=left+rand()*282-50,y=top+rand()*30+4,sz=rand()*34+3;
        rect(x,y,sz,1,palette[pick([2,2,3])]);
        rect(x+5,y+1,sz*.4,1,palette[3]);
    }
    for(let y=-15;y<=15;y++)for(let x=-15;x<=15;x++){
        const d=Math.hypot(x,y);
        if(d<14.4){
            let k=variant?(y<7?8:7):d<10.6?0:d<11.3?5:d<12.8?8:d<13.5?6:5;
            if(!variant && d<10.6 && Math.abs(x)>7 && rand()<.4)k=2;
            px(cx+x,cy+y,palette[k]);
        }
    }
    line(cx-52,cy+5,cx+44,cy+5,palette[6]);
    line(cx-11,cy+5,cx+11,cy+5,palette[7]);
    line(cx+4,cy+9,cx+32,cy+9,palette[5]);
    for(let layer=0;layer<3;layer++){
        let x=left-6;
        while(x<left+256){
            const w=Math.floor(rand()*11+4), roof=top+Math.round(37+layer*8+rand()*13-(rand()<.19?14:0));
            rect(x,roof,w,65,palette[2-layer]);
            rect(x+(x>cx?0:w-2),roof,2,63,palette[3-layer]);
            if(rand()<.43)rect(x+2,roof-3,w-4,3,palette[2-layer]);
            if(rand()<.33)rect(x+2,roof-7,1,7,palette[2-layer]);
            for(let a=x+2;a<x+w-2;a+=3)for(let b=roof+3;b<top+64;b+=4)if(rand()<.27)
                rect(a,b,1,2,pick([palette[4],palette[5],palette[6],palette[7]]));
            x+=w+Math.floor(rand()*3);
        }
    }
    if(!variant){
        for(let i=0;i<34;i++){
            const sign=i%2===0?1:-1;
            let x=cx+sign*(63+rand()*88);
            fibre([[x,-7+top],[x+rand()*31-24,top+16],[x-sign*32,top+10+rand()*27],[x-sign*(16+rand()*40),top+29+rand()*31]],
                rand()*3+.6,0,-2,deep);
        }
        for (let j=0;j<7;j++){
            let x=left+38+j*31,y=top+49;
            if(Math.abs(x-cx)<23)continue;
            fibre([[x-15,y+19],[x-22,y+7],[x+9,y-10],[x,y-rand()*29]],4,0,-2,deep);
        }
    }else{
        for(let i=0;i<6;i++){
            let x=left+80+i*6, y=top+9+Math.round(rand()*13);
            line(x-2,y-1,x,y+1,palette[1]);line(x,y+1,x+2,y-1,palette[1]);
        }
        for(let x=left;x<left+256;x++){
            let y=top+58+Math.round(2*Math.sin(x*.14)+3*Math.sin(x*.03));
            rect(x,y,1,13,palette[0]);
        }
    }
    for(let i=0;i<6;i++){
        rect(left+i,top,1,64,palette[0],255-i*30);
        rect(left+255-i,top,1,64,palette[0],255-i*30);
    }
}
// Etched hub: the transparent centre leaves the ability name readable.
area=[0,320,128,448];
for(let y=-64;y<64;y++)for(let x=-64;x<64;x++){
    const r=Math.hypot(x,y),a=Math.atan2(y,x);
    if(r>62.7)continue;
    let c=0x100e16,alpha=118;
    if(r>60.6){c=deep[3];alpha=255}
    else if(r>59){c=0x9b6064;alpha=225}
    else if(r>46){
        if(r>56 || Math.cos(32*a)>.975){c=0x110e14;alpha=242}
        else if(Math.cos(64*a)>.74&&r>50){c=0x956061;alpha=205}
        else if(r<47.5&&Math.cos(8*a)>.10){c=0xe29078;alpha=164}
        else{c=0x1c131c;alpha=202}
    }
    px(x+64,y+384,c,alpha);
}
for(let i=0;i<4;i++){
    const a=i*Math.PI/2, u=Math.cos(a),v=Math.sin(a);
    for(let x=48;x<=61;x++){
        const w=Math.round((61-x)*.32);
        for(let y=-w;y<=w;y++)px(64+u*x+v*y,384+v*x-u*y,deep[Math.abs(y)==w?6:x<=54?4:7]);
    }
}
// Small embossed technical paper for specimen cards, kept dark under labels.
area=[128,320,384,416];
for(let i=0;i<8;i++)fibre([[353+rand()*57,345+rand()*54],[242+rand()*187,366],[254+rand()*52,305],[173+rand()*211,312]],1.8,0,-1,deep,138);
for(let i=0;i<23;i++){
    let x=128+6+i*11;
    rect(x,325,1,(i%4===0?4:2),0xdd8c79,i%4===0?146:76);
    rect(x,409,1,1,0xba857a,85);
}
for(let i=0;i<4;i++){
    line(368-5*i,404,364-5*i,409,0xd68371,1,155);
}
// Standard lossless RGBA image, no external dependencies or embedded metadata.
function word(i){const b=Buffer.alloc(4);b.writeUInt32BE(i>>>0);return b}
function chunk(key,bytes){
    let block=Buffer.concat([Buffer.from(key),bytes]);
    let crc=0xffffffff;
    for(const v of block){
        crc^=v;
        for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);
    }
    return Buffer.concat([word(bytes.length),block,word(~crc)]);
}
let rows=Buffer.alloc(H*(W*4+1));
for(let y=0;y<H;y++)pixels.copy(rows,y*(W*4+1)+1,y*W*4,(y+1)*W*4);
fs.writeFileSync(out,Buffer.concat([
    Buffer.from('89504e470d0a1a0a','hex'),
    chunk('IHDR',Buffer.concat([word(W),word(H),Buffer.from([8,6,0,0,0])])),
    chunk('IDAT',deflateSync(rows,{level:9})),chunk('IEND',Buffer.alloc(0))]));
