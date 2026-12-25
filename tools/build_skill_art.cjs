#!/usr/bin/env node
// Registry for the skill pictograms and the optional colour studies.
// Production masks live in skill_silhouettes.cjs. Only --colour-study uses Blender output.
// --pack and --proof render the same monochrome art to different directories.
'use strict';
const sharp = require('sharp'), fs = require('node:fs'), path = require('node:path');
const ink='#120f1a', shade='#302839', black='#492435', steel='#7f889b', light='#cdd2d5', bone='#fff1d7', white='#fffdf3',
      garnet='#75142a', red='#c32139', flame='#ff5040', hot='#ff9762', gold='#ffcf78', pale='#fff4c6',
      deep='#21435f', blue='#349ac8', sky='#71edff';
const p=(d,f=bone,s=ink,w=2.4)=>'<path d="'+d+'" fill="'+f+'" stroke="'+s+'" stroke-width="'+w+'"/>';
const f=(d,c)=>p(d,c,'none',0);
const l=(d,c=bone,w=2.6)=>p(d,'none',c,w);
const g=(t,v)=>'<g transform="'+t+'">'+v+'</g>';
const place=(v,x=0,y=0,s=1,a=0)=>g('translate('+x+' '+y+') rotate('+a+') scale('+s+')',v);
const at=(v,x=48,y=48,s=1,a=0)=>place(g('translate(-48 -48)',v),x,y,s,a);
const mirror=v=>g('translate(96 0) scale(-1 1)',v);
const pair=v=>v+mirror(v);
const repeat=(n,draw)=>Array.from({length:n},(_,i)=>draw(i)).join('');
const dot=(x,y,r,c=bone,b='none',w=2)=>'<circle cx="'+x+'" cy="'+y+'" r="'+r+'" fill="'+c+'" stroke="'+b+'" stroke-width="'+w+'"/>';
const ring=(x,y,r,c,w)=>dot(x,y,r,'none',c,w);
const spark=(x,y,s=1,c=gold)=>place(f('M0 -14L3 -3L11 0L3 3L0 14L-3 3L-11 0L-3 -3Z',c)+dot(0,0,2,white),x,y,s);
const chip=(x,y,s=1,a=0,c=steel)=>place(p('M-5 1L-3 -6L4 -3L6 2L1 6Z',c,ink,1.6)+f('M-5 1L-3 -6L4 -3L0 1Z',bone),x,y,s,a);
const impact=(x,y,s=1,a=0)=>place(f('M-28 -30L-8 -11L-10 -35L-2 -18L12 -45L9 -19L30 -35L15 -10L41 -14L18 1L9 7L-6 8L-19 0L-38 -14L-15 -11Z',red)+
  f('M-23 -19L-4 -6L-5 -21L2 -10L14 -29L10 -8L29 -15L17 0L5 5L-16 2Z',flame)+f('M-22 -6L-2 -1L6 -17L8 -4L23 -6L7 4L-5 4Z',pale),x,y,s,a);
const skid=f('M1 52L45 42L56 51L15 55L33 51ZM9 67L57 54L64 62L34 66L41 62ZM8 34L41 31L38 37Z',red)+
  f('M3 53L49 46L41 50ZM18 65L55 57L52 61ZM10 36L36 33L29 36Z',hot);
const debris=chip(13,75,.8,-23)+chip(31,89,.7,68)+chip(82,77,.9,20)+chip(68,87,.5,0,red);
const blast=impact(48,84,1)+debris+f('M8 87L36 80L54 86L89 83L69 91L25 91Z',shade)+f('M7 86L37 80L49 85L59 86L87 83L69 90L50 88L40 85Z',bone);
const tiles=[], names=new Set();
function tile(ids,image) {
  const keys=ids.split(' ');
  for (const k of keys) {
    if (names.has(k)) throw Error('Repeated skill '+k);
    names.add(k);
  }
  if (!image || image.includes('undefined') || image.includes('NaN')) throw Error(ids);
  tiles.push({keys,image});
}

// Jointed silhouettes. Long cuffs, bevels on the boots and an angular mask
// keep the pose readable at 20-24 GUI points. Rear limbs are in shadow.
function link(a,b,r,t,back=false,arm=false) {
  const [x,y]=a, dx=b[0]-x,dy=b[1]-y,h=Math.hypot(dx,dy);
  const shape='M-'+r+' 1L-'+r*.72+' -'+r*.72+'L'+r*.5+' -'+r*.73+'L'+r+' 1L'+t+' '+(h+1)+'L0 '+(h+t*.6)+'L-'+t+' '+h+'Z';
  return place(p(shape,back?shade:steel,ink,3)+
    f('M-'+r+' 1L-'+r*.72+' -'+r*.72+'L'+r*.5+' -'+r*.73+'L'+r*.32+' '+h*.35+'L-'+t*.7+' '+h+'L-'+t+' '+h+'Z',back?steel:light)+
    f('M-'+r+' 1L-'+r*.72+' -'+r*.72+'L'+r*.52+' -'+r*.73+'L-'+r*.27+' '+h*.25+'L-'+t+' '+h*.73+'Z',back?light:bone)+
    f('M'+r+' 0L'+t+' '+(h+1)+'L0 '+(h+t*.6)+'L-'+t*.6+' '+h+'L'+r*.44+' '+h*.51+'Z',back?black:shade)+
    (arm?f('M-'+(r+.4)+' 2L-'+r*.5+' -'+r*.64+'L'+r*.83+' -'+r*.15+'L-'+r*.13+' '+h*.4+'L-'+t+' '+h*.9+'L-'+r*.48+' '+h*.25+'Z',back?red:flame):''),
    x,y,1,Math.atan2(dy,dx)*180/Math.PI-90);
}
function leg([base,knee,ankle,angle],back){
  return link(base,knee,8.1,5.5,back)+link(knee,ankle,6.1,4,back)+
    place(p('M-5 -5L4 -4L6 0L14 4L14 7L3 8L-6 6Z',back?shade:steel)+
      f('M-5 -5L4 -4L6 0L13 4L6 4L0 2L-4 2Z',back?steel:bone)+l('M-5 5L6 7L14 6',flame,2),ankle[0],ankle[1],1,angle);
}
function arm([base,elbow,knuckle,angle=0],back) {
  return link(base,elbow,6.4,4.4,back)+link(elbow,knuckle,6.3,4.4,back,true)+
    place(p('M-5 1L-6 -4L-1 -7L6 -5L7 2L2 6L-3 5Z',back?shade:steel)+f('M-6 -3L-1 -7L6 -5L5 -1L0 -2L-3 2Z',back?light:white)+l('M-5 4L2 5L6 2',red,2.5),...knuckle,1,angle);
}
const mask=p('M-10 0L-8 -8L-2 -12L6 -10L10 -3L8 0L9 3L5 10L-2 9L-9 5Z',steel,ink,2.8)+
  f('M-10 0L-8 -8L-2 -12L6 -10L10 -3L2 -5L-3 2L-5 7Z',bone)+f('M-3 0L2 -5L10 -3L7 0L9 3L5 10L-1 7Z',shade)+
  f('M-3 0L8 -3L6 1L0 3Z',flame)+f('M2 0L8 -2L5 0Z',pale)+f('M8 3L5 9L1 6Z',light);
function run({hips:h,chest:c,head,legs,arms,trail=true,front=false}) {
  const wind=trail?place(f('M0 0Q-11 -10 -23 -5L-39 -10L-26 0L-19 -1L-28 3L-12 2L-3 9L5 6Z',red)+
       f('M1 0L-8 -1L-15 -4L-25 -4L-37 -9L-26 -2L-17 -1L-9 4Z',flame),...c):'';
  return wind+leg([h,...legs[0]],true)+arm([c,...arms[0]],true)+
    link(c,h,11,8,false)+leg([h,...legs[1]],false)+
    link(h,c,7.8,11,false,true)+
    place(p('M-13 -3L-7 -9L6 -8L13 -3L11 5L4 10L-8 8Z',light)+
      f('M-13 -3L-7 -9L6 -8L13 -3L-1 -2L-10 3Z',white)+
      f('M-11 1L-2 1L12 -3L6 7L2 11L-6 6Z',red)+
      f('M-8 0L-1 1L10 -3L0 5Z',hot),...c,1,front?0:-12)+
    place(mask,head[0],head[1],head[3]||1,head[2]||0)+arm([c,...arms[1]],false);
}


// 01 · Locomotion
const jumper=run({hips:[45,55],chest:[46,32],head:[54,19,-9],legs:[[[36,65],[25,77],28],[[66,49],[68,66],23]],arms:[[[66,28],[74,11],12],[[27,40],[18,53],-12]]});
const sprinter=run({hips:[46,55],chest:[60,35],head:[74,23,16],legs:[[[31,67],[13,59],118],[[69,54],[63,76],10]],arms:[[[70,48],[86,34],5],[[37,33],[26,47],-11]]});
const climber=run({hips:[46,48],chest:[44,30],head:[54,20,-11],legs:[[[43,67],[59,83],-20],[[65,40],[72,57],-86]],arms:[[[62,23],[76,11],18],[[27,41],[15,33],0]]});
const wall=p('M79 4L92 1L92 86L79 93Z',shade)+f('M80 5L86 3L86 83L80 88Z',light)+f('M79 5L82 4L82 88L79 92Z',white)+
  l('M79 19L92 14M79 39L92 34M79 60L92 55M79 80L92 75',ink,3);
const diver=run({hips:[43,54],chest:[60,39],head:[73,34,28],legs:[[[31,49],[15,45],117],[[31,64],[14,70],99]],arms:[[[69,37],[86,44],11],[[49,50],[34,44],-25]],trail:false});
const sail=pair(p('M47 39Q20 15 3 13L13 57L20 50L30 65L35 56L46 70Z',garnet,ink,3)+
   f('M4 14L40 37L17 44L13 56Z',red)+f('M18 47L38 42L30 63Z',flame)+
   f('M3 13Q21 16 47 39L41 47L20 36L14 57L10 29Z',steel)+f('M3 13Q18 14 46 37L40 37L11 23L11 34Z',bone)+
   p('M10 23L37 38L44 48L33 44L30 59L24 39Z',shade,ink,1.7)+f('M10 23L37 38L44 46L29 38Z',light));
const wing=p('M45 68Q21 58 4 6Q23 24 41 30L46 46L40 41L47 55Z',steel,ink,3)+
   p('M10 32L24 41L43 51L45 72Q23 65 10 32Z',light)+p('M17 54L33 62L45 69L45 80Q29 75 17 54Z',shade)+
   f('M5 7L19 20L41 30L44 40L20 27L11 20Z',white)+f('M9 16Q21 34 40 39L46 52L31 44L25 45Z',shade)+
   f('M14 36L39 50L41 58L26 49Z',bone)+f('M19 55L42 66L43 71L32 69Z',light)+
   f('M14 21Q22 38 42 44L45 54L32 45Z',flame)+f('M22 44L42 58L44 65L34 59Z',red)+f('M29 58L44 68L43 75Z',flame);
const gliding=pair(p('M48 36L35 37L17 24L12 29L23 42L38 49L42 61L39 78L45 87L48 79Z',shade)+f('M48 39L26 33L19 26L14 29L22 39L36 43L45 56L48 51Z',light)+f('M37 40L48 43L48 58L42 54Z',red)+f('M44 57L48 61L48 78L43 72Z',steel)+f('M12 26L15 20L23 24L20 31L13 30Z',bone)+l('M17 31L32 40',bone,3))+
   p('M36 26L40 17L48 13L56 17L60 26L57 38L48 47L39 38Z',shade,ink,3)+pair(f('M36 26L40 17L48 13L48 25L40 30L40 36Z',bone)+f('M39 29L48 32L48 37L42 35Z',flame)+f('M42 38L48 40L48 45Z',light));
const flight=pair(wing)+p('M48 18L56 33L59 50L53 68L48 87L43 68L37 50L40 33Z',shade)+
   pair(f('M48 22L43 34L41 49L48 45Z',bone)+f('M37 46L48 53L48 67L42 61Z',red)+f('M38 45L48 50L48 55Z',hot))+
   place(mask,48,28,.8)+f('M42 58L48 66L54 58L48 95Z',flame)+f('M46 64L48 67L50 64L48 83Z',pale);
tile('jump_1 jump_2 jump_3 jump',impact(41,88,.8)+f('M18 83L22 51L27 71L28 54L34 85ZM54 81L59 59L61 88Z',red)+chip(12,84,.6)+chip(61,87,.7,34)+jumper);
tile('sprint_1 sprint_2 sprint',skid+f('M2 27L48 26L54 32L20 31ZM13 77L50 70L37 76Z',flame)+sprinter+f('M4 86L47 81L67 83L90 82L73 87Z',steel));
tile('wall_1 wall_2 wall',wall+impact(78,54,.52,-90)+f('M64 91L71 63L73 81L76 74L73 88Z',flame)+chip(51,82,.6,66)+chip(59,90,.4)+climber);
tile('glide_1 glide_2 glide',f('M4 48L16 66L17 79ZM92 48L80 66L79 79Z',flame)+sail+gliding);
tile('air_dash_plus dash',f('M6 11L49 29L31 44L12 43L29 31ZM5 77L41 72L59 55L49 78L22 87Z',red)+
  f('M7 12L48 29L34 32ZM20 85L48 70L59 55L49 75Z',hot)+skid+diver+
  f('M2 59L54 51L27 59ZM6 32L52 36L16 39Z',flame)+f('M19 57L53 51L33 56Z',pale));
tile('wing_speed_1 wing_speed_2 wing_speed_3 wing_speed',flight);


// 02 · Faces, grasp and biomass
const face=pair(p('M48 5L29 10L18 23L14 45L23 40L19 58L32 82L48 92Z',steel,ink,3)+
  f('M48 6L28 12L19 25L16 42L27 30L33 35L48 30Z',bone)+
  f('M30 15L34 26L48 29L48 10Z',light)+f('M21 29L27 18L26 28L21 35Z',white)+
  f('M28 32L48 28L48 79L33 69L26 53L22 46Z',shade)+
  f('M24 44L48 53L46 59L31 56Z',red)+f('M28 47L44 53L40 55L32 52Z',hot)+
  f('M20 54L36 68L48 68L48 90L33 79Z',black)+f('M23 57L42 75L48 75L48 82L35 77Z',flame)+
  f('M26 31L36 30L48 44L48 47L35 38Z',light));
const hood=face+f('M45 9L51 9L49 29L57 35L48 45L44 36Z',bone)+f('M45 57L48 49L51 57L54 63L48 69L42 63Z',steel);
const hand=p('M29 87L29 71L20 57L7 40L9 32L16 31L33 47L22 17L26 11L34 12L44 37L42 9L49 4L55 9L56 36L65 12L74 11L76 18L68 42L82 28L90 29L91 36L77 59L67 74L70 90Z',steel,ink,3)+
  f('M9 34L16 31L34 47L43 58L34 59L22 48L11 43ZM22 17L27 12L33 13L43 40L35 42ZM42 10L49 5L51 9L52 34L46 40ZM65 13L73 12L65 42L59 37ZM83 29L90 30L73 53L70 46Z',bone)+
  f('M22 49L35 54L47 42L61 39L73 50L61 73L67 89L30 86L34 70Z',shade)+
  f('M18 46L34 56L47 45L44 57L58 50L49 67L47 88L40 86L40 71ZM67 48L72 51L61 74L67 88L56 85L55 68Z',red)+
  f('M34 57L42 61L43 83L39 69ZM52 62L62 52L54 65L55 80L51 74Z',hot)+
  l('M13 43L19 38M28 31L36 26M44 23L55 22M62 26L72 31M78 36L85 42',shade,2);
const orb=(x,y,s=1,c=red,h=hot)=>place(p('M0 -27Q27 -25 28 0Q26 28 0 28Q-27 27 -28 0Q-26 -25 0 -27Z',garnet,ink,3)+
  f('M-24 0Q-20 -27 4 -23Q17 -22 23 -7L15 2L-12 15Z',c)+
  f('M-22 -5Q-14 -23 2 -22L-8 -16L-14 0Z',bone)+
  f('M-15 15Q3 24 21 -6Q21 12 6 17L11 13L1 22Z',h)+spark(-8,-11,.58,white),x,y,s);
const spill=f('M4 81Q30 78 25 63L55 68Q59 78 88 75L76 82L90 84L50 90L17 86Z',garnet)+f('M2 80L30 72L39 78L56 79L45 83L23 81ZM53 86L73 81L86 83Z',flame);
const blob=spill+orb(50,44,1.32)+orb(25,62,.64)+orb(69,65,.53)+orb(15,28,.34)+orb(83,14,.28)+
  f('M34 55L30 43L46 52L58 35L55 48L71 40L55 58L38 67Z',shade)+f('M40 57L50 52L63 44L53 56L45 61Z',hot);
const reticle=repeat(4,i=>g('rotate('+i*90+' 48 48)',l('M14 38Q18 19 38 14M48 3V23',ink,10)+l('M14 38Q18 19 38 14',bone,5)+l('M48 3V23',flame,6)));
const profile=p('M0 36L6 19L20 10L23 1L18 -7L17 -25L25 -36L45 -34L48 -30L48 39Z',steel)+
  f('M8 21L26 11L33 20L42 24L23 22L3 34ZM17 -23L25 -35L45 -34L34 -28L29 -22L23 -7Z',bone)+
  f('M24 4L33 13L46 16L30 12L23 7ZM27 -21L44 -18L44 6L28 -4Z',shade);
const switchFace=place(profile,5,45,1.05)+g('translate(90 59) scale(-.92 .92)',profile)+
  p('M45 10L66 4L80 15L82 29L87 41L80 57L68 66L49 55L57 39L48 42L54 21Z',red)+
  f('M47 12L66 6L79 16L81 28L61 22L58 32L58 18Z',bone)+
  f('M60 25L82 30L74 36L83 39L69 53L61 47Z',shade)+f('M64 32L82 31L69 37Z',hot)+
  f('M37 5L55 19L44 39L55 36L36 81L38 51L30 55L44 23Z',flame)+l('M49 22L38 48L48 43L39 71',pale,2);
const fist=p('M17 88L18 63L7 45L8 23L18 16L25 20L32 9L45 10L50 15L59 9L72 15L74 21L83 21L90 30L83 58L65 73L64 89Z',steel,ink,3)+
  f('M8 24L19 16L26 26L22 40L12 45L9 40ZM27 21L32 10L45 10L48 16L43 35L28 39ZM50 17L59 10L72 16L65 36L49 35ZM75 22L83 22L89 31L81 44L69 39Z',bone)+
  f('M14 43L29 34L41 34L47 24L45 37L63 35L73 24L69 42L81 42L90 30L82 59L64 73L64 89L24 88L23 66Z',shade)+
  f('M21 64L32 58L48 66L70 50L80 50L62 70L59 86L28 88Z',red)+f('M23 61L32 68L34 84L31 79ZM36 64L46 70L60 65L47 84Z',hot)+
  p('M13 51L27 36L53 35L58 43L51 52L38 51L30 63L24 72Z',light)+f('M14 51L30 38L52 36L56 42L35 43L25 56Z',white)+
  l('M25 20L24 32M49 15L46 30M74 21L68 35',ink,3);
tile('mode',hood);
tile('grab consume',at(hand,47,48,.96,-12)+orb(49,53,.52,flame,gold)+spark(50,52,.87));
tile('target_lock lock',at(hood,48,49,.57)+reticle+dot(48,48,5,flame,ink,1.8)+dot(48,48,2,pale));
tile('disguise',switchFace);
tile('biomass',blob);
tile('none stance',at(fist,49,46,.95,8));


// 03 · Weapon silhouettes. Talons curve forward, blade has a broad spine,
// the hammer is built from separate impact plates around a wrapped fist.
const saber=p('M7 75L23 68L34 45L37 51Q57 18 92 3Q83 48 52 68L31 75L17 92L5 91Z',steel,ink,3.2)+
  f('M10 76L25 67L33 48L35 58Q70 17 92 4L65 42L39 66L16 84Z',bone)+
  f('M37 56Q62 19 91 4Q69 27 67 35L45 57Z',light)+
  f('M92 4Q84 43 53 66L30 75L16 90L6 89L23 75L30 62L47 57L67 36L62 48Z',shade)+
  f('M10 86L26 64L40 62L77 29L59 53L45 60L54 62L33 68L19 83Z',red)+
  f('M11 84L25 68L37 65L55 51L42 65L30 68Z',hot)+l('M84 17Q74 42 53 59',light,2.4);
const talon=p('M-9 3L-5 -6Q23 -13 50 1Q18 -3 -5 10Z',steel,ink,3)+
  f('M-8 1L-5 -6Q22 -12 49 1Q21 -4 4 0Z',bone)+f('M-7 2L24 -3L-3 7Z',red)+
  f('M-7 2L13 -1L-4 4Z',hot);
const claws=p('M4 85L18 42L38 23L64 22L77 43L69 63L47 64L24 90Z',shade)+
  f('M4 85L17 43L32 33L23 52L18 68L34 57L24 84L21 90Z',steel)+f('M5 86L18 42L32 31L20 53L17 65Z',bone)+
  place(talon,27,33,1.04,-33)+place(talon,44,38,1.03,-18)+place(talon,51,52,.89,3)+place(talon,42,63,.77,27)+
  f('M9 88L25 53L40 44L32 54L51 48L38 63L29 64Z',red)+f('M13 83L21 64L42 51L26 67Z',hot);
const slab=p('M-16 -17L-3 -21L13 -18L17 -9L16 15L8 19L-14 18L-18 7Z',shade,ink,3)+
  f('M-16 -17L-3 -20L13 -17L9 -8L-6 -5L-16 1Z',bone)+f('M-17 1L-7 -6L10 -8L14 -14L9 4L-6 12L-15 8Z',steel)+
  f('M-10 11L9 4L15 -9L14 8L-5 16Z',red)+f('M-9 12L6 5L1 12Z',hot);
const hammer=p('M11 85L14 57L7 30L39 8L74 21L91 53L66 74L45 72L29 93Z',black,ink,3)+
  f('M15 86L38 49L66 66L43 71L28 90Z',red)+l('M19 87L34 62L51 66',hot,3)+
  place(slab,24,33,.98,-20)+place(slab,55,25,1.14,23)+place(slab,73,46,.95,36)+place(slab,38,53,1.1,-14);
const lash=p('M5 87Q12 63 45 64Q77 62 73 43C69 18 27 14 26 38L38 31L34 52L10 61L13 51C-6 0 65 -8 87 26C107 61 66 81 44 79L53 86L29 85L10 93Z',shade,ink,3)+
  f('M13 50Q3 13 39 11Q70 5 88 29Q65 12 48 17Q21 16 23 41L35 33L30 45L11 60Z',bone)+
  f('M6 88Q18 64 45 65Q85 61 74 41Q94 65 52 72L25 76Z',light)+
  f('M13 57L29 39L22 54ZM15 86Q25 73 47 74Q96 65 82 29L90 42L90 54Q77 79 41 77L45 82Z',red)+l('M22 80Q80 72 85 54',hot,2);
const bicep=p('M6 67L15 47L26 37L32 17L53 6L68 15L68 30L60 36L46 32L41 42L49 48L60 40L76 38L87 46L93 73L70 86L43 87L18 80Z',red,ink,3)+
  f('M7 66L25 38L31 18L53 7L66 15L66 23L57 18L48 23L41 25L29 49L23 71Z',bone)+
  f('M16 69L29 46L39 29L28 64L36 58L27 77Z',flame)+
  f('M29 65Q47 30 76 39L87 48L75 53L66 47L57 59L40 70Z',bone)+
  f('M41 69L60 47L76 48L87 65L65 74L45 75L31 70Z',flame)+
  f('M48 26L66 22L67 31L58 35L45 31ZM20 74L43 77L62 68L52 68L75 51L89 52L92 73L70 84L44 86Z',shade)+
  f('M55 80L84 63L86 72L71 80Z',steel)+l('M36 16L43 25M46 11L52 20M55 9L62 18',shade,2.3);
function rope(path,w=13) {
  return l(path,ink,w+4)+l(path,garnet,w)+l(path,flame,w*.57)+g('translate(-1 -1)',l(path,bone,w*.2));
}
const worm=p('M-4 6Q-3 -16 15 -27L11 -17L23 -21Q6 -4 5 9Z',steel)+f('M-3 4Q1 -18 15 -27L8 -11Z',bone)+f('M-2 4L21 -20L4 7Z',flame);
const vines=rope('M18 85C73 58 -12 33 18 16',11)+rope('M16 84C12 48 57 54 45 29',14)+rope('M24 87C40 72 82 85 77 57C73 39 51 55 68 29',11)+
  place(worm,18,20,.84,-68)+place(worm,46,29,.91,-26)+place(worm,69,29,.95,6)+
  p('M4 91L17 58L25 68L45 59L38 72L56 76L32 82L27 91Z',shade)+f('M5 90L16 61L18 78L42 61L29 77L43 77L23 83Z',bone)+l('M12 88L25 79L37 79',red,3);
tile('claws toggle',claws);
tile('blade',saber);
tile('hammerfists hammer',hammer);
tile('whipfist whip',lash);
tile('muscle_mass muscle',bicep);
tile('tendrils',vines);


// 04 · Carapace and senses
const sh=pair(p('M48 3L10 18L12 47L20 66L48 93Z',steel,ink,3)+
  f('M48 4L10 18L13 44L18 25L48 15Z',bone)+f('M48 11L17 24L21 51L29 65L48 82Z',shade)+
  f('M13 39L21 59L48 84L48 91L22 66Z',light)+f('M21 30L27 50L48 66L48 38Z',red)+
  f('M20 29L48 42L48 50L32 42L37 52L27 43Z',hot)+f('M27 22L48 15L48 31L43 35Z',steel))+
  f('M48 5L55 38L48 80L41 38Z',bone)+f('M48 14L53 39L48 78Z',steel);
const thornShield=p('M42 13L26 2L27 21L9 10L15 35L3 29L14 59L39 90L46 54Z',shade,ink,3)+
  f('M26 3L42 16L45 30L32 21ZM10 12L36 32L42 51L20 39ZM4 31L29 53L39 77L15 56Z',bone)+
  f('M15 23L35 34L42 53L27 41ZM9 42L30 55L36 70L21 58Z',steel)+
  f('M14 36L37 49L45 69L27 51ZM16 58L34 71L39 86Z',flame)+f('M26 17L39 24L42 35Z',red);
const twin=pair(thornShield)+spark(48,29,1.32)+spark(46,69,.55,flame);
const suit=pair(p('M48 13L35 6L32 18L11 20L3 43L18 41L23 59L28 84L48 92Z',shade,ink,3)+
  f('M4 41L11 20L30 17L25 28L16 33L10 33Z',bone)+f('M16 33L25 28L32 19L40 31L22 42Z',steel)+
  f('M22 32L34 23L47 34L48 58L27 49Z',light)+f('M22 32L35 24L42 30L31 32L27 40Z',white)+
  f('M26 38L48 48L48 58L29 48Z',red)+f('M25 34L41 44L46 50L35 44Z',hot)+
  f('M27 54L48 63L48 69L32 64ZM32 69L48 76L48 81L33 76Z',steel)+f('M33 10L48 20L48 30L39 22Z',bone))+
  f('M43 32L48 36L53 32L51 54L48 65L45 54Z',garnet)+l('M48 38V53',flame,3);
function eye(shell,iris,gleam){
  return p('M4 49Q46 -8 92 49Q48 103 4 49Z',shade,ink,3)+
    f('M4 49Q46 1 92 49Q46 88 4 49Z',shell)+
    f('M10 49Q49 14 86 49Q49 75 10 49Z',light)+
    dot(48,47,21,iris,ink,3)+ring(48,47,15,gleam,3.4)+
    f('M48 28L55 45L48 65L41 45Z',ink)+dot(39,37,5,white)+dot(57,55,2,pale);
}
const thermal=pair(f('M10 33Q22 8 44 11L33 16L39 18L23 22Z',flame)+f('M15 65Q25 82 44 83L29 77L34 76Z',hot))+
  eye(bone,red,gold)+f('M46 22L53 6L51 16L59 13L54 25Z',gold);
const infected=pair(p('M6 40L4 19L25 30L21 9L41 25L47 15L48 41Z',steel)+f('M4 19L27 32L12 31ZM21 9L42 26L31 25Z',bone)+
  f('M5 64L27 66L17 84L34 73L43 91L48 68Z',red)+l('M8 65L27 66L20 80',hot,2.5))+
  eye(garnet,shade,flame)+dot(48,47,6,flame)+dot(48,47,3,pale);
const gaze=ring(48,47,38,sky,2)+orb(48,47,1.26,deep,sky)+at(eye(bone,blue,sky),48,47,.81)+spark(71,20,1.25,sky)+
  spark(18,70,.7)+dot(82,67,7,deep,sky)+dot(80,64,2.6,bone);
const spike=p('M0 -44L12 -5L12 16L0 29L-12 16L-12 -5Z',shade,ink,2.7)+
  f('M0 -44L3 -9L-6 13L-10 1Z',bone)+f('M0 -41L10 -7L8 12L2 -6Z',steel)+
  f('M0 -10L6 7L0 26L-6 9Z',red)+f('M0 -8L1 8L-3 14L-5 9Z',hot);
const quill=place(spike,0,0,1)+f('M0 14L6 23L0 41L-6 23Z',red)+f('M-3 20L0 27L0 39L-5 23Z',hot);
const fan=pair(place(spike,24,51,.89,-30)+place(spike,37,50,1.06,-12))+
  pair(p('M48 56L36 52L19 60L12 77L23 74L36 84L48 91Z',shade)+f('M14 75L20 60L37 53L44 60L25 64Z',bone)+f('M20 70L47 76L48 87L31 79Z',red))+
  place(mask,48,47,1.32,-1)+f('M43 61L48 64L54 59L48 85Z',flame);
const crownWings=pair(p('M45 51L33 40L23 19L2 6L8 40L21 52L12 52L31 70L42 73Z',garnet)+
  f('M2 6L22 19L36 43L45 51L22 39L10 17L16 39L29 54L12 44Z',bone)+f('M3 10L21 25L11 21L18 48L8 39Z',steel)+
  f('M12 52L40 60L41 69L25 61Z',hot)+f('M12 26L43 49L44 58L23 49Z',red)+f('M16 35L39 50L24 44Z',flame))+
  place(spike,48,43,.79)+pair(f('M28 70L48 76L48 92L36 84Z',flame)+f('M35 72L48 76L48 84Z',bone));
tile('shield',sh);
tile('heller_shield_parry parry',twin);
tile('armor',suit);
tile('thermal_vision vision',thermal);
tile('infected_vision',infected);
tile('gaze_vacuole',gaze);
tile('backspines',fan);
tile('sovereign_wings',crownWings);


// 05 · Claws and contact skills
const slash=p('M2 27Q33 -9 83 -9Q44 2 2 27Z',flame,ink,2)+f('M5 25Q42 -7 82 -8Q44 -3 5 25Z',bone);
const cuts=place(slash,0,18,1,-4)+place(slash,4,34,1.08,-4)+place(slash,15,50,1,-3);
const rift=f('M6 86L36 79L23 75L42 69L47 78L63 73L59 82L89 81L62 87L46 85L32 93L35 86Z',flame)+
  f('M7 87L35 81L55 82L85 81L62 85L45 84L34 90L38 84Z',bone);
const rising=place(spike,49,53,1.12,7)+impact(47,78,.57)+rift+debris;
const impactSlice=at(sprinter,47,43,.8)+f('M2 39L40 34L34 42L12 45Z',red)+
  p('M2 84Q72 75 91 18Q96 48 61 72L72 72Q43 86 2 84Z',red)+
  f('M2 84Q72 75 91 18Q84 67 2 84Z',pale)+l('M41 88Q82 77 91 54',flame,3);
const lunge=at(diver,40,39,.91,38)+at(claws,67,64,.6,78)+f('M1 23L39 34L32 39L21 37ZM23 3L51 24L38 21ZM7 49L38 57L32 61Z',flame)+spark(76,77,1);
const extend=f('M35 29L65 17L53 34L21 48ZM36 67L61 45L64 60L46 76Z',red)+at(claws,33,63,.72)+
  p('M44 10L84 7L91 40L79 36L76 25L53 46L44 36L66 18L52 20Z',bone)+f('M46 36L74 15L83 11L77 24L52 44Z',flame);
const cube=p('M48 11L86 29L86 68L48 89L10 68L10 29Z',steel,ink,3)+
  f('M48 11L86 29L48 50L10 29Z',light)+f('M48 50L86 29L86 68L48 89Z',shade)+
  f('M10 29L48 11L71 22L50 22L28 32L49 45L48 50Z',bone)+
  f('M10 29L48 50L48 62L41 51L33 58L24 44L18 42L17 56Z',light)+
  f('M53 53L81 39L73 60L66 54L58 70Z',steel)+
  l('M25 44L32 53L29 58L39 71M56 44L68 51L66 58L78 65M31 23L43 30L48 27L59 37',shade,3);
const throwing=skid+at(hand,34,62,.73,42)+f('M18 24L44 17L36 24ZM12 49L37 41L40 45L21 53ZM51 79L79 52L73 69Z',flame)+
  at(cube,63,33,.74,16)+chip(84,70,.61)+chip(30,14,.7,43);
const bore=skid+at(wall,46,49,1.0)+impact(75,49,.76,-90)+at(sh,45,46,.94,17)+chip(73,10,.8)+chip(87,66,.84)+chip(76,86,.72);
const reinforced=at(wall,48,48,1)+at(impact(75,49,.9,-90),49,51,.95)+at(twin,45,48,.9,15)+chip(84,13,.7)+chip(83,75,.71)+f('M5 36L30 55L5 70L16 54Z',hot);
const cartridge=p('M-17 -6L2 -6Q12 -5 19 0Q13 6 2 6L-17 6Z',gold)+f('M-15 -6L1 -6L15 -1L-13 0Z',white)+f('M-8 1L7 2L18 0L6 6L-9 6Z',red)+l('M-11 -6L-11 6',shade,2.5);
const reflect=at(sh,31,58,.71,-15)+l('M83 74L44 43L74 21',ink,11)+l('M83 74L44 43L74 21',flame,7)+l('M82 73L44 43L74 21',pale,2)+
   place(cartridge,76,19,1,-34)+impact(43,45,.5,82)+spark(44,45,.97);
tile('groundspike',rising);
tile('range',extend);
tile('damage',at(impact(54,61,.92),44,58)+at(cuts,47,56,.99,-12)+spark(66,29,.83));
tile('dashing_slice slice',impactSlice);
tile('pounce',lunge);
tile('reach_1 reach_2 reach_3 reach',f('M3 71L38 20L50 20L29 46ZM30 87L78 56L77 66Z',flame)+at(saber,44,52,.89)+spark(79,15,1.23));
tile('block_throw_1 block_throw_2 block_throw_3 block_throw',throwing);
tile('shield_borer',bore);
tile('shield_borer_boost_1 shield_borer_boost_2',reinforced);
tile('kinetic_reflection',reflect);


// 06 · Critical reserve and finishers
function heart(c=red,h=flame,m=hot,b=garnet){
 return p('M49 88L12 53Q-4 31 13 15Q31 0 48 23Q65 0 83 15Q100 31 84 53Z',b,ink,3)+
   f('M10 44Q3 23 19 15Q33 8 48 28Q59 9 76 14Q91 18 87 40L62 61L46 79Z',c)+
   f('M12 39Q8 25 24 15L35 17L15 42L32 38L48 56L73 22L83 26L80 38L47 70Z',h)+
   f('M15 37Q12 27 22 20L32 18L20 33ZM53 32Q64 14 77 20L68 24L59 37Z',bone)+
   f('M18 52L47 73L78 48L48 81Z',m);
}
const ecg='M4 51L26 51L36 39L46 64L57 27L64 51L91 51';
const energy=heart(blue,sky,bone,deep)+l(ecg,ink,9)+l(ecg,white,4);
const up=p('M0 -19L18 -3L10 -3L10 15L-10 15L-10 -3L-18 -3Z',flame,ink,3)+f('M0 -17L1 11L-6 11L-6 -6L-11 -6Z',bone);
const cross=p('M-7 -20L7 -20L7 -7L21 -7L21 7L7 7L7 20L-7 20L-7 7L-20 7L-20 -7L-7 -7Z',red,ink,3)+
  f('M-5 -18L4 -18L4 -5L18 -5L18 3L4 3L4 18L-5 18L-5 3L-18 3L-18 -5L-5 -5Z',bone);
const bolt=p('M53 5L26 49L42 51L32 91L73 37L55 38L75 5Z',gold,ink,3)+f('M56 6L33 44L50 44L38 77L66 40L50 42L69 6Z',pale);
const rocket=pair(f('M46 76L6 9L23 23L19 4L41 39L43 8L48 17Z',red)+
  f('M10 12L35 41L42 63L28 46ZM25 13L41 33L45 48Z',flame)+f('M29 27L44 46L46 61Z',gold));
const grave=pair(place(spike,18,57,.68,-25)+place(spike,33,56,.89,-15))+place(spike,48,50,1.04)+blast;
const target=ring(48,48,27,garnet,7)+ring(48,48,24,flame,3)+dot(48,48,9,red,bone,2);
const spiral=repeat(6,i=>g('rotate('+i*60+' 48 48)',rope('M48 48C22 41 60 27 26 15',7.5)+place(worm,31,17,.52,-86)));
const bomb=pair(p('M46 43L34 8L27 18L7 14L17 36L4 45L23 50L9 76L34 72L47 91Z',garnet)+
  f('M48 50L11 17L36 29L34 12L48 31ZM43 69L15 72L31 61L9 45Z',flame))+
  orb(47,46,1.17)+orb(21,58,.55)+orb(71,28,.47)+orb(69,69,.64)+
  p('M25 44L34 37L43 38L48 21L53 38L70 44L55 50L51 67L42 53Z',hot,garnet,2)+spark(47,44,1.4,pale);
const charge=at(heart(),43,49,.84,-6)+at(bolt,56,47,1)+f('M73 60L86 46L84 58L93 55L75 80Z',flame);
tile('critical_mass critical',energy);
tile('critical_mass_boost_1 critical_mass_boost_2 critical_mass_boost_3',at(energy,42,44,.9)+place(up,73,67,1.08)+spark(77,16,.7,sky));
tile('adrenaline_surge adrenaline',charge);
tile('bulletdive_drop dive',rocket+blast+at(diver,46,40,.94,90)+spark(49,77,.9));
tile('groundspike_graveyard graveyard',grave);
tile('tendril_barrage barrage',spiral+orb(48,48,.69)+spark(48,47,1.2));
tile('critical_pain pain',at(reticle,65,32,.72)+at(target,65,32,.7)+
  p('M5 80L20 49L38 40L40 49L68 28L54 59L41 67L21 90Z',red)+
  f('M6 80L38 41L29 57L67 29L34 66Z',bone)+f('M14 85L45 63L56 48L46 71L28 90Z',flame)+spark(64,30,1.4));
tile('bio_bomb',bomb);


// 07 · Quill mechanics
const arc=p('M7 50C3 24 23 6 52 9L51 1L76 18L50 31L51 21Q19 18 7 50Z',flame)+
  f('M8 46Q13 7 54 10L53 5L72 18L58 15Q22 10 8 46Z',bone);
const returnArc=arc+at(arc,48,48,1,180);
const orbit=p('M4 73Q12 52 40 41Q69 20 91 23Q94 40 59 58Q17 85 4 73Z','none',ink,8)+
  l('M4 73Q12 52 40 41Q69 20 91 23Q94 40 59 58Q17 85 4 73Z',light,4.5)+l('M5 72Q12 59 43 40M89 29Q76 54 35 68',flame,3);
const chain=place(quill,29,43,.91,25)+place(quill,65,53,.94,25);
const relay=at(returnArc,48,49,1.03,12)+place(quill,48,48,.88,40);
const wedge=at(sh,39,56,.84)+place(quill,63,38,1.08,-132)+spark(47,56,.8)+chip(19,88,.56,49);
const recall=at(hand,26,61,.69,24)+place(quill,69,28,.77,-122)+
  l('M85 54Q58 86 35 60',red,9)+l('M85 53Q58 81 35 59',pale,3.5)+f('M32 55L57 57L37 78Z',bone);
const absorbQuill=at(heart(),35,58,.76)+place(quill,64,33,.85,44)+orb(79,73,.39)+orb(64,61,.23);
const ringed=orbit+place(quill,48,48,1.04,-7)+l('M17 74Q55 64 81 42',bone,4)+spark(65,56,1.06)+dot(17,37,5,flame,pale);
tile('quill_relay_1 quill_relay_2',relay);
tile('quill_wedge_1 quill_wedge_2',wedge);
tile('quill_reach quill_recall',recall);
tile('quill_harvest',absorbQuill);
tile('quill_orbit',ringed);


// 08 · Survival and metabolism
const drop=(c=red,h=flame,m=hot)=>p('M48 3C44 21 15 36 15 59Q15 88 48 92Q82 88 81 59C80 37 53 23 48 3Z',c,ink,3)+
  f('M48 7C42 27 18 38 17 56Q20 82 47 84Q73 76 69 55C62 31 49 26 48 7Z',h)+
  f('M46 19Q41 31 28 45Q21 56 30 66L34 52L45 39Z',bone)+f('M34 72L46 80L67 66L58 77L46 83Z',m)+dot(33,48,4,white);
const bioDNA=l('M25 11L69 11M32 29L66 29M31 68L65 68M26 86L71 86',steel,5)+
  rope('M20 4C18 47 81 49 76 91',13)+
  l('M77 5Q74 32 47 47Q18 63 21 91',ink,17)+l('M77 5Q74 32 47 47Q18 63 21 91',light,11)+
  l('M74 4Q70 30 44 44Q18 60 19 88',bone,4);
const ribs=suit+pair(f('M25 27L46 33L46 72L39 65L38 49L25 40Z',garnet)+
  f('M21 28L43 32L46 38L29 35ZM31 39L44 42L46 48L34 45ZM34 52L46 54L46 61L36 58Z',bone));
const stitches=pair(p('M46 6L25 17L7 36L21 44L6 69L28 88L42 77L37 64L45 43L40 29Z',red)+
  f('M46 7L28 18L9 37L17 39L28 26ZM7 68L27 49L39 48L19 73L29 86Z',hot)+
  f('M34 24L12 40L21 45L38 34L28 54L40 52Z',garnet))+
  l('M31 20L65 35M29 49L68 42M32 67L63 60M39 78L56 73',ink,10)+l('M31 20L65 35M29 49L68 42M32 67L63 60M39 78L56 73',bone,5);
const shell=at(sh,48,49,.94)+at(bioDNA,48,44,.51);
const band=place(p('M-20 -20L-7 -19L0 -5L7 -19L20 -20L10 0L20 20L8 19L0 6L-8 19L-20 20L-10 0Z',red),48,48);
const grow=at(blob,39,53,.83)+place(up,71,30,1.2)+spark(77,73,.85);
const nourish=at(hand,47,49,.93)+at(drop(),51,40,.72)+place(cross,71,68,1.08);
const agile=skid+at(blob,56,55,.85,11)+f('M2 33L41 34L38 39ZM11 70L49 67L48 74Z',pale);
tile('vitality vitality_2 vitality_3 vitality_4 health health_hud',heart()+l(ecg,ink,9)+l(ecg,bone,4));
tile('regeneration',at(returnArc,48,48,.99,-20)+at(heart(),48,48,.75)+place(cross,48,48,.79));
tile('assimilation assimilation_2',nourish);
tile('adaptation',shell);
tile('adaptation_percent',at(ribs,43,46,.88)+at(heart(),69,66,.55)+spark(71,64,.7));
tile('tissue_regeneration',stitches+place(cross,70,68,1.05));
tile('tissue_regeneration_percent',heart()+at(stitches,46,43,.63));
tile('slime_size_1 slime_size_2 slime_size_3',grow);
tile('slime_decay_1 slime_decay_2 slime_decay_3',at(sh,48,48,1.02)+at(drop(),48,47,.57)+spark(45,41,.68,white));
tile('slime_mobility_1 slime_mobility_2 slime_mobility_3',agile);


// 09 · Five native organ cores
const muscle=p('M6 83L19 59Q25 22 58 20L84 4L92 12L77 47Q60 77 30 77L14 92Z',garnet,ink,3)+
  f('M8 81L19 59L23 47L33 32L47 24L57 22L84 6L62 30L49 33L37 42L24 64Z',bone)+
  f('M8 83L36 51L31 49L45 37L58 32L88 9L70 32L46 46L31 66ZM17 91L36 64L81 34L68 56L50 69L29 74Z',flame)+
  f('M13 85L54 44L73 35L41 59L36 67L58 61L30 74L15 91Z',red)+
  f('M14 89L24 70L47 60L28 76ZM40 50L50 39L70 30L83 14L75 31L66 38Z',hot)+
  l('M41 60L64 43M54 61L64 53',bone,2);
const plates=repeat(3,i=>place(pair(p('M48 5L9 26L12 45L26 34L48 48Z',shade,ink,3)+
  f('M48 8L12 27L13 39L24 27L48 17Z',i===0?white:light)+f('M48 15L24 27L35 29L48 36Z',steel)+
  f('M48 44L26 30L40 34L48 31Z',red)),i*3,43-i*21,1-i*.07));
const jaw=pair(p('M48 5L25 12L7 35L14 65L31 86L48 92Z',garnet,ink,3)+
  f('M48 8L26 15L11 34L15 54L27 64L48 76Z',red)+
  f('M48 22Q8 25 24 59L48 82Z',ink)+
  p('M48 9L26 16L11 34L21 61L27 34L36 43L41 30L48 38Z',bone,ink,2.2)+
  f('M15 35L21 53L21 35L36 24L47 22L48 14L26 21Z',steel)+
  p('M48 72L41 60L35 70L25 48L22 69L32 84L48 91Z',light)+
  f('M25 51L37 74L31 73L29 79L24 67ZM40 62L48 72L48 78L37 74Z',bone))+
  f('M41 11L55 11L48 31Z',bone)+f('M43 86L48 72L53 86Z',white);
const suction=rope('M19 83C4 34 89 71 71 24Q62 6 41 20',22)+place(worm,41,19,1.2,-115)+
  dot(74,33,7,bone,garnet,3)+dot(67,51,6,bone,garnet,3)+dot(44,56,5,bone,garnet,3)+dot(26,63,4,bone,garnet,2)+
  f('M6 89L5 72L16 81L29 70L36 90Z',red)+spark(30,32,.83);
const crest=pair(p('M47 28L30 8L27 36L4 20L11 59L32 82L47 89Z',shade,ink,3)+
  f('M5 21L26 41L34 63L22 57L27 68L11 52Z',light)+f('M5 21L25 40L29 54L15 40L12 46Z',bone)+
  f('M30 9L45 37L41 59L28 37Z',steel)+f('M30 9L40 40L31 33Z',bone)+f('M14 55L37 66L47 86L28 73Z',flame))+
  place(spike,48,43,.93)+f('M43 70L48 74L53 70L48 89Z',bone);
tile('organ_muscle',muscle);
tile('organ_carapace',plates);
tile('organ_jaw',jaw);
tile('organ_grasp',suction);
tile('organ_crest',crest);

// 10 · Persistent growth. A small linked double loop marks uncapped traits.
const loop=l('M0 2C-25 -30 -32 25 -5 5L4 -5C28 -24 24 27 0 2Z',ink,12)+l('M0 2C-25 -30 -32 25 -5 5L4 -5C28 -24 24 27 0 2Z',gold,6)+l('M-17 -2Q-13 -11 -5 -4M4 -5Q14 -14 17 -4',white,2);
function trait(v) { return at(v,41,41,.89)+place(loop,69,73,1.18,-14); }
const clock=dot(46,47,36,deep,ink,4)+ring(46,47,33,bone,5)+l('M46 20V47L65 55',hot,6)+dot(46,47,5,white);
tile('infinite_vitality',trait(heart()));
tile('infinite_strength',trait(fist));
tile('infinite_skill_power',trait(at(impact(47,61,1.14),47,55,1)+at(bolt,42,46,.98)));
tile('infinite_resilience',trait(sh));
tile('infinite_recovery',trait(at(drop(),48,48,.97)+place(cross,50,54,1.13)));
tile('infinite_mobility',trait(sprinter));
tile('infinite_biomass_consumption',trait(jaw));
tile('infinite_quill_swarm',trait(pair(place(quill,29,50,.84,-26))+place(quill,48,47,.97)));
tile('infinite_quill_duration',trait(clock+place(quill,57,48,.97,27)));


// 11 · Manual: wheel, evasions, carried targets
const dial=ring(48,48,34,ink,18)+repeat(8,i=>g('rotate('+i*45+' 48 48)',p('M34 9L48 5L61 9L56 24L48 22L39 24Z',i?steel:flame)+
   f('M34 10L48 5L61 10L48 11L40 15Z',i?bone:pale)));
const tumble=run({hips:[41,58],chest:[47,36],head:[58,26,24],legs:[[[26,69],[12,67],135],[[63,56],[68,75],5]],arms:[[[71,48],[84,56]],[[31,44],[19,58]]],trail:false});
const second=p('M2 39L13 15L34 17L40 35L34 46L47 62L32 73L5 65L5 51L15 45Z',steel)+
  f('M4 36L14 16L34 17L38 26L18 24L13 34ZM6 64L6 51L15 46L30 50L10 54Z',bone)+
  f('M15 45L8 36L22 38L37 31L34 45L25 49Z',shade);
const victim=place(second,9,0,.86,-2);
const walk=at(sprinter,50,52,.84)+victim+rope('M18 64Q27 36 52 45Q75 52 33 62',7);
const fling=at(hand,29,66,.63,64)+at(tumble,69,27,.53,46)+
  f('M5 32Q52 0 87 49L47 27L59 27Q42 15 5 32Z',flame)+f('M20 30L46 9L35 31Z',hot)+l('M47 78L85 61',bone,3);
const shoe=p('M26 8L60 12L54 44L73 56L85 64L85 74L26 76L14 64L21 49Z',shade,ink,3)+
  f('M27 8L55 12L49 35L41 22L25 28ZM22 42L35 51L53 44L74 56L82 66L68 62L42 61L22 55Z',bone)+
  f('M27 28L43 26L47 50L32 46L23 38Z',steel)+f('M16 60L30 65L56 63L81 67L83 75L28 75Z',red)+l('M20 63L38 69L76 69',hot,3);
const smash=(tool,s=.78,a=161)=>blast+at(tool,48,39,s,a)+spark(48,75,.97);
const hookHold=mirror(at(lash,44,45,.95,5))+at(victim,68,53,.76,-7)+rope('M49 62Q62 46 84 50',8);
const slam=blast+at(tumble,53,53,.79,141)+p('M9 56Q9 12 63 9L61 3L85 18L56 31L61 20Q25 14 9 56Z',flame)+f('M10 51Q15 11 61 12L56 16Q23 15 10 51Z',pale);
const web=repeat(6,i=>g('rotate('+i*60+' 48 48)',l('M48 48L48 3',red,6)+l('M48 48L48 3',hot,2)+l('M48 14Q53 29 77 31M48 27Q54 34 66 37',bone,3)));
const tackle=run({hips:[43,52],chest:[48,31],head:[57,17,4],legs:[[[31,67],[17,78],56],[[69,37],[58,61],2]],arms:[[[65,30],[74,16]],[[24,37],[36,24],0]],trail:false});
tile('wheel',dial+at(claws,49,49,.49));
tile('wheel_page',at(dial,41,46,.9)+at(sh,48,49,.58)+place(up,73,65,1,90));
tile('dodge',skid+at(tumble,44,50,.89,22)+at(arc,43,47,1.08,18));
tile('walking',walk);
tile('grab_throw',fling);
tile('whip_grab',hookHold);
tile('heavy',at(impact(53,59,1.2),43,54,1)+at(victim,68,61,.89,20)+at(hammer,37,36,.71,54)+spark(55,56,1.12));
tile('rake',at(victim,71,44,.91,27)+at(claws,37,51,.86,19)+at(cuts,62,52,.75,-32));
tile('flurry',at(victim,61,41,.86,-8)+at(vines,47,54,.92,10)+rope('M19 84Q42 89 74 38',8));
tile('stomp',blast+at(shoe,48,38,.85,8));
tile('held_slam',slam);
tile('block_slam',smash(cube,.84,12));
tile('species',at(crest,49,45,.94)+at(jaw,47,57,.76));


// 12 · Manual: weapon motions and quick combinations
const shock=f('M7 46L22 34L14 9L37 22L49 2L55 24L80 8L75 33L93 48L72 55L83 81L55 69L46 92L35 68L13 85L20 57Z',red)+
  f('M17 46L29 35L27 24L44 36L48 20L56 36L70 24L64 40L83 49L60 56L65 68L51 61L46 77L39 58L22 67L30 52Z',hot);
const dart=p('M5 78L20 58L41 53L64 33L54 29L91 8L83 44L74 37L48 66L23 70L10 89Z',shade,ink,3)+
  f('M5 78L19 59L41 53L65 33L55 28L91 8L71 30L45 58L21 64Z',bone)+f('M11 86L23 66L46 60L88 15L77 34L82 42L73 36L50 64L25 69Z',flame);
const straight=skid+at(fist,52,48,.88,81)+impact(81,42,.46,90);
const soundWave=pair(l('M16 12Q-6 45 17 82',bone,5)+l('M25 25Q11 46 25 70',flame,6));
const palms=pair(at(hand,22,52,.5,39))+spark(48,46,1.53,pale);
tile('blade_dash',skid+at(sprinter,41,48,.82)+at(saber,58,54,.9,7)+spark(80,28,.78));
tile('hammer_slam',smash(hammer,.9,150));
tile('muscle_special',impact(76,35,.57,90)+tackle+spark(71,39,.85));
tile('whip_stab',skid+dart+spark(82,20,.88));
tile('net',web+orb(48,48,.63)+spark(48,48,.77));
tile('quill_heavy',pair(place(quill,30,47,1.03,-7))+impact(47,81,.5));
tile('quill_link',chain+rope('M36 33L57 59',7));
tile('quill_mix',at(fan,48,54,.82)+pair(place(quill,23,37,.72,-19))+spark(46,24,1.26));
tile('back_parry',at(twin,46,48,.89,24)+at(arc,45,48,.96,-40)+spark(73,33,1.02));
tile('pound',smash(fist,.89,163));
tile('clap',shock+palms);
tile('strike',straight);


// 13 · Captured organ abilities. Keys match the server's source, never
// display text, entity names or configurable key bindings.
const track=repeat(4,i=>place(p('M-6 9Q-11 -10 0 -11Q11 -11 6 9Q0 16 -6 9Z',bone)+f('M-4 7L4 -3L3 8L0 10Z',steel),16+i*20,30+(i===1||i===2?-10:5),1,i*17-26))+
  p('M16 66Q18 53 37 40Q48 31 61 43L79 62Q87 86 62 81L46 76L27 82Q9 83 16 66Z',red)+f('M18 64L37 43Q46 37 54 42L37 54L28 73L19 77Z',bone)+f('M60 58L76 70L73 76L50 69L39 71Z',flame);
const horned=pair(p('M48 22L30 29L16 23L4 9L8 35L22 48L18 64L32 62L38 84L48 90Z',shade,ink,3)+
  f('M5 10L14 21L32 31L25 42L13 34Z',bone)+f('M9 26L29 36L24 46L13 37Z',steel)+
  f('M30 31L48 23L48 72L44 57L31 47Z',light)+f('M21 47L44 53L40 61L28 57Z',red)+
  f('M37 64L48 69L48 85L41 80Z',steel))+l('M41 77L44 79M54 77L52 79',ink,4);
const wave=p('M4 66C17 73 25 57 34 42C56 0 89 23 90 49C75 36 60 44 67 55L75 52Q76 69 88 65Q50 99 4 66Z',deep)+
  f('M5 67Q28 72 44 32Q71 8 90 49Q70 26 58 47Q51 68 75 65L63 71Q43 74 42 62L24 72Z',blue)+
  f('M22 64Q35 31 58 24Q84 20 89 47Q72 30 61 40L57 51L52 44L44 54L47 41Z',bone)+f('M49 78L78 68L61 79L32 78L12 69Z',sky);
const tail=p('M13 18Q32 12 49 34Q62 12 87 12Q83 40 63 48L49 77L32 48Z',steel)+
  f('M15 19L39 27L49 35L46 48L29 30L33 39ZM53 37L71 18L86 13L66 37L56 40L52 57Z',bone)+
  f('M23 25L44 39L49 58L56 46L76 28L66 48L52 74L41 63L36 46Z',red)+l('M41 50L48 67L51 56',hot,3);
const legKick=skid+at(shoe,57,45,.85,-40)+f('M8 80L58 61L47 76L22 81ZM24 19L36 30L23 26Z',flame);
const wingfall=pair(wing)+l('M48 12V69',ink,14)+l('M48 12V69',bone,8)+place(up,48,71,.97,180);
const scythe=p('M5 86L37 42L13 33L6 11Q73 -5 90 71Q57 32 44 46L17 93Z',steel,ink,3)+
  f('M6 11Q69 -5 90 71Q63 20 21 18L29 28L18 30Z',bone)+f('M12 19L32 29L48 20L44 28L73 43L48 38L22 70L37 40L16 35Z',red)+l('M14 85L43 43',hot,3);
const tongue=at(jaw,31,52,.71)+rope('M27 62C40 87 70 73 67 49Q65 25 84 18',11)+orb(82,19,.38);
const stream=at(wave,47,55,.89)+orb(54,28,.38,blue,sky)+dot(32,28,6,bone,deep)+dot(70,10,4,sky);
const splash=p('M6 82L23 65L27 43L42 53L52 15L59 40L86 24L70 57L90 49L76 75Z',deep)+
  f('M10 79L32 57L28 42L42 56L53 18L48 60L84 26L61 67L87 54L67 73Z',sky)+
  f('M9 79L42 64L31 51L50 60L51 42L53 63L69 50L60 70Z',bone)+dot(26,26,7,blue,bone)+dot(71,10,4,sky)+dot(81,77,5,blue);
const heat=f('M6 78L21 50L27 61L63 13L58 33L92 8L73 50L88 45L71 70L39 81L9 89Z',red)+
  f('M5 82L41 45L35 59L82 23L61 62L79 54L57 71Z',hot)+f('M7 84L56 47L39 71L63 61L48 76Z',pale);
const inkCloud=orb(31,52,1,shade,steel)+orb(62,53,.94,shade,steel)+orb(58,24,.69,shade,steel)+
   f('M20 47Q32 37 43 47L63 33L68 61L53 66L57 76L18 70Z',shade)+f('M18 66L51 57L76 65L55 68L62 76L33 82L41 71Z',ink)+dot(19,15,6,shade,light)+dot(76,80,6,steel);
const quake=at(plates,48,51,.82,-28)+at(arc,49,49,1.1,-60)+at(arc,49,49,1.1,120);
const echo=soundWave+at(infected,48,48,.53)+dot(48,48,5,pale);
const venom=at(jaw,33,37,.71,-30)+at(drop(blue,sky,white),67,58,.67,-23)+dot(42,82,6,sky,ink)+dot(84,28,5,bone);
tile('organ:elastic_tendon',skid+at(track,61,35,.72,28)+f('M4 87L39 56L35 70ZM28 89L56 69L53 77Z',hot));
tile('organ:olfactory_turbinate',at(track,39,56,.79,-16)+at(track,76,24,.43,12)+spark(81,59,.65));
tile('organ:ramming_horn',skid+at(horned,52,51,.93,24));
tile('organ:patagial_wing',wingfall);
tile('organ:caudal_propulsor',tail+at(wave,47,67,.81));
tile('organ:hydraulic_extensor',impact(35,82,.85)+at(legKick,53,37,.76,-32));
tile('organ:cutting_blade',scythe);
tile('organ:dactyl_club',blast+place(slab,47,51,1.51,24)+place(slab,60,19,.74,9));
tile('organ:ballistic_tongue',tongue);
tile('organ:cnidocyte_battery',at(bolt,35,41,.84,13)+place(quill,57,54,.92,44)+spark(79,25,1.04,sky));
tile('organ:electric_organ',at(soundWave,48,48,.95)+at(bolt,45,48,.94));
tile('organ:quill_field',pair(place(quill,25,46,.74,-39)+place(quill,37,47,.85,-15))+place(quill,48,44,.91));
tile('organ:venom_gland',venom);
tile('organ:corrosive_gland',splash);
tile('organ:bipartite_reactor',heat);
tile('organ:silk_gland',web+at(track,48,50,.49));
tile('organ:ink_sac',inkCloud);
tile('organ:rolling_shield',quake);
tile('organ:chromatophore',at(switchFace,42,46,.85)+at(infected,63,65,.64)+l('M42 86L85 44',ink,8)+l('M42 86L85 44',bone,4));
tile('organ:echolocation',echo);
tile('organ:blastema_niche',at(muscle,42,44,.87)+place(cross,68,69,1.12));


// 14 · Captured techniques: burst, projectile, casting
const shot=(c,h,m)=>dot(0,0,19,c,ink,3)+dot(-4,-4,14,h)+f('M-16 -1L-11 -11L-3 -16L5 -14L-7 -7L-8 0Z',white)+f('M-7 10Q12 12 14 -7Q17 11 5 13Z',m);
const frost=shot(steel,light,sky),fire=shot(flame,gold,pale),clot=shot(garnet,red,hot);
const volley=obj=>skid+place(obj,39,24,.86)+place(obj,35,72,.94)+place(obj,70,45,1.11);
const flameBall=at(heat,46,51,1.13,3)+place(fire,68,31,1.21)+spark(72,23,.79);
const pulse=repeat(3,i=>place(l('M26 8Q62 48 26 88',ink,10)+l('M26 8Q62 48 26 88',[bone,hot,flame][i],6),37-i*9,i*11,1-i*.22));
const beams=p('M7 73L63 22L59 30L93 7L68 46L67 39L23 89Z',red)+f('M7 81L86 15L23 84Z',pale);
const bottle=p('M35 8L62 8L63 22L57 25L58 37L78 57L75 81L62 90L31 90L18 78L19 54L39 37L39 24L32 22Z',deep,ink,3)+
  f('M36 9L61 9L62 21L35 21ZM43 27L49 27L49 37L24 66L22 55L42 38Z',bone)+
  f('M23 56L39 52L61 57L72 53L76 66L73 79L63 86L33 86L22 75Z',blue)+
  f('M24 57L45 55L58 59L71 56L58 65L35 64L30 72Z',sky)+dot(52,70,6,white)+dot(60,45,4,bone)+spark(75,29,.67,sky);
const skull=p('M19 52Q9 7 48 6Q87 7 77 52L71 65L66 67L65 85L30 85L29 66L20 61Z',light,ink,3)+
  pair(f('M21 42L41 49L39 61L25 60Z',shade)+f('M24 48L39 51L35 56L28 55Z',flame)+f('M22 34L30 16L46 11L35 24Z',white)+l('M38 75L38 85',shade,4))+
  f('M48 56L54 68L42 68Z',shade)+l('M48 76L48 85',ink,3);
const fangs=pair(p('M45 84Q8 58 13 7Q48 30 45 84Z',light)+f('M13 7L42 81L26 65L16 43Z',bone)+f('M13 7Q47 30 44 81L34 62Z',steel)+f('M14 48L42 79L45 87L21 73Z',flame));
const gust=l('M11 36L49 36C79 36 74 2 47 12L40 19M5 54L66 54C95 54 92 23 80 25M20 69L45 69Q66 68 62 83L48 86',ink,11)+
 l('M11 36L49 36C79 36 74 2 47 12L40 19M5 54L66 54C95 54 92 23 80 25M20 69L45 69Q66 68 62 83L48 86',bone,6)+
 l('M9 55H67M17 37H49M28 70H47',sky,3.2);
const spikesDown=pair(place(quill,20,42,.7,196))+place(quill,48,50,1,180);
const glare=f('M7 36L35 28L48 3L61 27L91 32L69 52L76 84L48 68L21 85L27 53Z',garnet)+
  f('M5 48L40 37L49 5L55 37L91 46L55 53L49 89L41 55Z',flame)+spark(48,46,2.43);
tile('preset:ghast_fireball',flameBall);
tile('preset:blaze_volley',volley(fire));
tile('preset:wither_skull',skid+at(skull,56,47,.94,16));
tile('preset:witch_potion',at(bottle,48,43,.95,19));
tile('preset:llama_spit',skid+place(frost,65,39,1.21)+f('M14 75L48 44L63 53Z',bone)+dot(19,33,6,bone));
tile('preset:snowball_volley',volley(frost));
tile('preset:shulker_bullet',at(returnArc,48,46,.97,18)+at(cube,47,49,.62,14)+spark(59,40,.89,sky));
tile('preset:breeze_wind',gust);
tile('preset:warden_sonic_boom',at(shock,35,48,.63)+pulse+spark(26,47,1.12,sky));
tile('preset:dragon_breath',at(inkCloud,39,52,.91)+at(beams,54,49,.93,3)+place(fire,75,29,.79));
tile('preset:dragon_dive',at(crownWings,46,35,.78)+blast+place(quill,48,46,.83,180));
tile('preset:evoker_fangs',at(fangs,48,49,.89)+rift+debris);
tile('preset:evoker_vex',at(sail,48,42,.99)+at(skull,48,42,.65)+f('M42 68L48 73L54 68L48 94Z',hot));
tile('preset:creeper_blast',shock+at(skull,48,47,.6));
tile('preset:enderman_blink',skid+at(hood,55,47,.88)+f('M14 40L76 32L38 41L18 43ZM4 56L58 49L45 57Z',sky)+spark(76,18,1,sky));
tile('preset:guardian_beam',at(beams,50,47,.99)+at(gaze,30,65,.65)+spark(78,20,1.26,sky));
tile('preset:squid_ink',at(inkCloud,35,60,.74)+at(inkCloud,60,33,.71)+spark(43,38,.63,sky));
tile('preset:bee_sting',skid+at(dart,48,48,.99,8)+l('M36 48L49 65M50 40L62 52',gold,6));
tile('preset:phantom_swoop',at(sail,48,37,.96,6)+at(hood,49,61,.64,10)+f('M7 52L22 86L30 65L25 76ZM88 54L76 83L68 70L73 75Z',flame));
tile('preset:dolphin_dash',skid+at(stream,53,47,.97,-14));


// 15 · Captured techniques: charge, strike, throw and heavy hits
const hoof=p('M22 18Q43 0 69 12L85 45L78 73L56 89L21 81L10 57Z',steel,ink,3)+
  f('M22 18L50 9L67 14L73 30L35 23L12 58Z',bone)+
  p('M37 30L59 29L71 44L67 70L54 79L30 69L23 54Z',shade)+
  f('M12 48L22 65L42 72L44 84L21 80L10 58ZM55 76L72 65L82 46L77 72L56 88Z',flame);

const rockfall=at(cube,26,28,.56,17)+at(cube,26,70,.46,15)+at(cube,64,49,.69,10)+chip(72,12,.72,-40)+chip(75,81,.89,20);
const root=rope('M50 86Q23 61 40 42Q54 19 23 11',11)+rope('M49 86C76 58 45 47 63 28Q66 19 87 14',12)+
  f('M21 12L45 20L36 27ZM58 41L62 22L73 23Z',bone);
tile('preset:ravager_roar',at(horned,32,47,.71,-8)+at(pulse,54,49,.89));
tile('preset:golem_uppercut',impact(52,46,.86)+at(fist,43,55,.89,7)+f('M4 71L11 38L15 56ZM68 91L88 36L84 75Z',flame));
tile('preset:horse_kick',impact(70,40,.8,60)+at(hoof,43,49,.84,-32));
tile('preset:horse_charge',skid+at(hoof,52,50,.86,25)+rift);
tile('preset:spider_web_leap',web+at(jaw,45,45,.59,13)+spark(70,69,.82));
tile('preset:beast_pounce',skid+at(track,55,47,.86,32)+at(slash,50,76,.89));
tile('preset:beast_gore',skid+at(fangs,55,46,.85,62)+spark(76,18,.74));
tile('preset:goat_ram',at(horned,47,47,.96,12)+at(arc,40,52,.91,59));
tile('preset:hunter_pounce',at(lunge,46,41,.92)+at(cuts,66,69,.61,-10));
tile('preset:hunter_slam',smash(claws,.79,139));
tile('preset:supreme_spike',blast+pair(place(spike,27,51,.8,-27))+place(spike,48,48,1.01));
tile('preset:supreme_charge',skid+at(suit,53,45,.89,33)+impact(75,51,.46,85));
tile('preset:supreme_devastator',shock+at(hammer,48,46,.73,17)+spark(73,41,1.07));
tile('preset:supreme_throw',at(throwing,44,50,.92)+at(cube,37,27,.43,-20));
tile('preset:goliath_eruption',grave+at(rockfall,44,48,.78));
tile('preset:goliath_charge',skid+at(crest,48,49,.88,51)+chip(80,73,.77)+chip(88,57,.53,10));
tile('preset:juggernaut_charge',skid+at(twin,53,49,.92,23)+spark(59,74,.72));
tile('preset:juggernaut_hammer',smash(hammer,.78,-77)+chip(77,21,.75)+chip(16,29,.68));
tile('preset:hydra_lash',at(slash,45,65,1.12,15)+at(vines,45,43,.9,14));
tile('preset:reaver_cross_slash',at(scythe,59,47,.81)+mirror(at(scythe,59,47,.81))+spark(48,52,.93));
tile('preset:reaver_pounce',at(diver,40,37,.84,40)+at(scythe,58,56,.78,99)+at(slash,49,79,.93));
tile('preset:broodmother_spore_burst',shock+orb(49,47,.87)+orb(22,67,.41)+orb(78,36,.5)+orb(47,16,.31));
tile('preset:broodmother_cocoon_toss',skid+orb(58,43,1.12)+at(web,58,43,.74));
tile('preset:amalgam_seismic_slam',blast+pair(at(hand,28,36,.62,171))+spark(48,72,.98));
tile('preset:amalgam_tendril_yank',at(suction,55,49,.94,38)+place(up,28,45,1.06,-90));
tile('preset:swarmer_leap',skid+at(jaw,56,44,.88,19)+dot(58,59,6,sky));
tile('preset:evolved_surge',shock+at(hood,48,46,.66)+at(bolt,49,48,.86,15));


// 16 · Captured techniques: venom, waves, control and support
const crimson=wave.replaceAll(deep,garnet).replaceAll(blue,red).replaceAll(sky,hot);
const pincers=pair(p('M26 7Q5 37 40 57L21 48L38 76Q-18 51 26 7Z',steel)+
  f('M26 7Q3 37 39 56L21 48L34 69Q-6 50 26 7Z',bone)+f('M21 38L38 45L29 31L43 33L26 15Z',red));
const iceRing=pair(place(quill,25,41,.76,167)+place(quill,37,49,.87,186));
const spirits=pair(place(mask,21,54,1.34,-13))+place(mask,48,37,1.82)+pair(f('M7 83L15 65L25 74L36 60L48 71L48 89Z',red)+f('M16 69L41 81L35 85L12 80Z',bone));
const troop=p('M10 39L17 17L36 6L66 11L82 26L87 45L79 41L76 59L65 81L44 90L21 76L15 59Z',steel,ink,3)+
  f('M11 38L18 17L36 7L63 12L79 23L47 16L31 22L25 34Z',bone)+f('M15 39L74 33L79 41L73 57L42 64L18 56Z',shade)+
  f('M20 43L73 38L63 49L45 55L27 51Z',red)+f('M28 43L53 42L39 49Z',hot)+
  p('M25 77L27 63L43 52L66 60L66 80L46 88Z',shade)+l('M37 70H55M38 78H54',light,3);
tile('preset:spider_pincer_scissors',pincers+at(jaw,48,66,.51));
tile('preset:spider_pain_beam',at(infected,32,63,.69)+at(beams,50,46,.95)+spark(74,22,1.06));
tile('preset:spider_leg_spikes',pair(place(spike,18,48,.74,12)+place(spike,37,50,.95,-14))+rift);
tile('preset:spider_flesh_volley',volley(clot));
tile('preset:spider_heavy_stamp',blast+spikesDown);
tile('preset:spider_devour_swallow',at(jaw,48,45,.98)+at(drop(),48,54,.46));
tile('preset:goddess_palm_combo',pair(at(hand,30,47,.76,-23))+spark(47,62,.99));
tile('preset:goddess_gaze_vacuole',shock+at(gaze,48,46,.78));
tile('preset:goddess_needle_rain',iceRing+place(quill,48,47,1.03,193)+rift);
tile('preset:goddess_blood_surf',crimson+orb(20,33,.4)+orb(36,12,.23));
tile('preset:goddess_spike_field',grave+spark(50,42,1.51)+spark(26,32,.67)+spark(73,23,.61));
tile('preset:goddess_sonic_cry',soundWave+at(jaw,48,47,.68));
tile('preset:greene_tendril_sweep',at(vines,36,42,.76,-22)+rope('M17 78Q67 94 84 35',10)+place(worm,84,36,.91,-22));
tile('preset:greene_orbs',volley(clot)+spark(66,43,1.11)+spark(34,23,.83)+spark(32,66,.8));
tile('preset:greene_boulder_barrage',rockfall);
tile('preset:greene_howl',at(jaw,29,49,.63,-22)+pulse);
tile('preset:greene_feeding_roots',root+at(drop(),28,35,.54)+rift);
tile('preset:greene_brood_call',spirits);
tile('preset:mod_acid_spit',skid+at(splash,54,41,.85,15));
tile('preset:mod_sonic_shriek',at(soundWave,48,48,.94)+at(shock,48,48,.5));
tile('preset:mod_spine_volley',skid+at(spikesDown,49,49,.99,-102));
tile('preset:mod_colossus_slam',blast+at(fist,48,38,.86,184)+chip(78,29,.92));
tile('preset:recon_mark',reticle+at(troop,48,50,.51)+dot(48,48,4,flame));
tile('preset:trooper_strike',at(troop,32,39,.73)+at(fist,60,62,.68,29));
tile('preset:heavy_strike',at(troop,32,39,.73)+at(hammer,61,59,.67,23));


// 17 · Options displayed alongside upgrades
const skyline=f('M4 87L4 43L21 43L21 27L36 27L36 47L47 47L47 13L65 13L65 36L76 36L76 25L90 25L90 87Z',shade)+
  f('M4 84L4 43L19 43L8 49ZM22 82L22 28L35 28L29 35ZM47 81L47 13L64 13L54 20ZM76 78L76 26L89 26L82 37Z',light)+
  repeat(3,i=>f('M33 '+(53+i*10)+'h7v5h-7ZM57 '+(28+i*14)+'h4v7h-4ZM66 '+(51+i*8)+'h5v4h-5Z',hot))+l('M4 84H91',red,4);
const sun=dot(42,39,32,garnet,red,5)+dot(42,39,24,flame)+dot(42,39,20,gold)+dot(52,35,22,shade);
const garment=pair(p('M48 17L36 8L14 17L3 56L18 66L24 49L22 86L48 91Z',shade,ink,3)+
 f('M4 54L14 18L35 9L25 21L17 24L11 51ZM19 55L22 24L26 37Z',light)+f('M4 55L18 61L16 67L3 62ZM22 78L46 82L46 88L22 85Z',red)+
 f('M35 8L46 20L48 60L28 24L35 25Z',bone)+f('M34 17L45 28L45 47Z',steel)+l('M26 66L37 55',light,3))+
 l('M48 32V90',hot,3);
const film=p('M6 18H90V78H6Z',steel,ink,3)+f('M12 30H84V66H12Z',shade)+repeat(5,i=>f('M'+(12+i*15)+' 21h9v6h-9ZM'+(12+i*15)+' 69h9v6h-9Z',bone))+
  p('M37 32L65 48L37 64Z',flame)+f('M39 34L55 44L39 51Z',bone);
const lens=dot(48,48,38,steel,ink,3)+ring(48,48,34,bone,4)+dot(48,48,27,shade)+ring(48,48,22,red,5)+
  f('M24 48Q28 23 53 26L48 39L35 47ZM49 63L68 49L66 60L58 66Z',hot)+dot(38,39,6,white)+dot(56,57,3,gold);
const camera=p('M6 25L26 25L35 12L63 12L70 25L90 25L90 81L6 81Z',steel)+
  f('M7 26H29L36 13L62 13L70 26H89L82 33H7Z',bone)+f('M7 42H89V79H7Z',shade)+dot(78,37,4,red)+at(lens,48,51,.7);
const tuning=p('M12 10L84 10L89 80L82 86H11L6 76Z',shade)+repeat(3,i=>place(l('M0 1V63',light,5)+p('M-9 -6H9V6H-9Z',flame,ink,3).replace('<path','<path transform="translate(0 '+[13,40,25][i]+')"'),26+i*22,16));
const pin=p('M48 89Q16 54 16 35Q16 6 48 6Q80 6 80 35Q80 55 48 89Z',red,ink,3)+
  f('M17 39Q16 9 45 6L30 24L24 46Z',bone)+dot(48,36,18,shade,hot);
const edges=pair(l('M8 32V13H30M8 65V83H30',bone,6));
const speaker=p('M6 36L22 36L44 14L44 82L22 60L6 60Z',steel)+f('M6 36H23L42 18L38 36L19 44H8Z',bone)+f('M23 43L42 31V77L23 60Z',red);
tile('outbreak_tuning',tuning);
tile('sky_effects',sun+at(skyline,48,60,.88));
tile('bulletdive_blocks',at(cube,48,64,.64)+rocket+place(quill,48,39,.76,180)+spark(48,65,.76));
tile('shield_borer_blocks',at(cube,62,40,.78)+at(sh,33,55,.75,22)+spark(56,51,.79));
tile('prototype_item_pickup',at(hand,40,60,.74,26)+at(saber,61,32,.72,24));
tile('prototype_block_pickup',at(hand,38,61,.72,42)+at(cube,62,33,.75));
tile('infection_zones',spill+pin+at(bioDNA,48,36,.39));
tile('wing_appearance',pair(wing)+spark(49,38,1.57));
tile('outfit',garment);
tile('cinematic_combat',at(film,48,48,.94,-12)+at(saber,51,47,.94));
tile('cinematic_strength',at(film,44,43,.88)+place(up,74,70,1.06));
tile('camera_preset',camera);
tile('camera_shake',soundWave+at(camera,48,48,.64,-14));
tile('camera_fov',edges+at(eye(bone,red,hot),48,48,.75));
tile('camera_execution',edges+at(skull,48,48,.74));
tile('camera_depth',lens+spark(78,25,.94));
tile('motion_blur',skid+at(film,57,47,.75)+l('M16 28H50M9 62H42',hot,3));
tile('extra_effects',glare+spark(19,19,.73)+spark(77,78,.83,hot));
tile('dynamic_audio',speaker+at(pulse,53,48,.91));

// 18 · The codex and fallback classes for arbitrary third-party behaviours
const book=pair(p('M47 23Q29 11 4 13L4 79L28 78L47 87Z',steel,ink,3)+
  f('M46 23L26 13L8 15L8 70L29 68L46 76Z',bone)+f('M44 28L19 22L13 24L13 65L33 66L44 71Z',shade))+
  at(bioDNA,48,48,.65);
tile('codex',book);
tile('kind_ranged',reticle+at(dart,46,47,.78));
tile('kind_goal',at(track,43,47,.81)+at(arc,47,48,1.09,35));
tile('kind_boss',at(crest,48,33,.78)+at(skull,48,62,.74));
tile('kind_animation',at(film,47,48,.97)+at(sprinter,48,43,.76));
tile('kind_melee',skid+at(fist,56,47,.84,45));

// Build steps and version pins are documented beside model_skills.py.
const mode=process.argv[2];
const proof=process.argv[3];
const models=['claws','blade','hammerfists','whipfist','muscle_mass','none','backspines','tendrils',
 'shield','armor','thermal_vision','infected_vision','sovereign_wings','gaze_vacuole','biomass','heller_shield_parry',
 'jump_1','sprint_1','wall_1','glide_1','air_dash_plus','wing_speed_1','mode','disguise'];
const modelCols=6,modelSize=64,cols=12,cell=40;
const other=tiles.filter(o=>!models.includes(o.keys[0]));
const rows=other.length/cols;
const ordered=models.map(k=>tiles.find(t=>t.keys[0]===k)).concat(other);
if(ordered.length!==tiles.length||ordered.includes(undefined)||!Number.isInteger(rows))throw Error('Invalid atlas inventory');
function svg(image,size=224){
  return Buffer.from('<svg xmlns="http://www.w3.org/2000/svg" width="'+size+'" height="'+size+'" viewBox="-2 -2 100 100" stroke-linecap="round" stroke-linejoin="round">'+image+'</svg>');
}
function readModel(name){
 const p=path.join(proof,name);
 if(!fs.existsSync(p))throw Error('Missing Blender output '+p);
 return p;
}
const pigment=[ink,shade,'#626678','#9da3af','#d2d0c8','#fff2da',garnet,red,flame,hot,gold,deep,blue,sky,'#9c4950'];
const rgb=list=>list.map(c=>[1,3,5].map(k=>parseInt(c.slice(k,k+2),16)));
function closest(palette,px,i){
 let score=Infinity,idx=0;
 for(let j=0;j<palette.length;j++){
   const c=palette[j],r=px[i]-c[0],g=px[i+1]-c[1],b=px[i+2]-c[2];
   const d=3*r*r+4*g*g+2*b*b;
   if(d<score){score=d;idx=j;}
 }
 return idx;
}
async function templates(){
 const art={},res=36,colors=rgb(pigment);
 for(const t of other){
   const px=await sharp(svg(await framed(t.image))).resize(res,res).ensureAlpha().raw().toBuffer();
   art[t.keys[0]]=Array.from({length:res},(_,y)=>Array.from({length:res},(_,x)=>{
     const i=4*(y*res+x);
     return px[i+3]<120?' ':closest(colors,px,i).toString(16);
   }).join(''));
 }
 fs.mkdirSync(proof,{recursive:true});
 fs.writeFileSync(path.join(proof,'profiles.json'),JSON.stringify({res,art,pigment,cols}));
 console.log('Relief profiles: '+Object.keys(art).length);
}
// Measure the visible projection once in a padded canvas. Keep every claw,
// particle and wing tip inside its own tile with at least one clear texel.
async function framed(image) {
 const probe=Buffer.from(svg(image,288).toString().replace('-2 -2 100 100','-24 -24 144 144'));
 const data=await sharp(probe).ensureAlpha().raw().toBuffer();
 let x0=288,y0=288,x1=-1,y1=-1;
 for(let y=0;y<288;y++)for(let x=0;x<288;x++){
   if(data[4*(y*288+x)+3]<48)continue;
   x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
 }
 if(x0<1 || y0<1 || x1>286 || y1>286 || x1<x0)throw Error('Invalid artwork bounds');
 const k=Math.min(1.10,184/Math.max(1+x1-x0,1+y1-y0));
 return place(image,48-k*((x0+x1+1)/4-24),48-k*((y0+y1+1)/4-24),k);
}

function emitIndex() {
 const java=[
   'package com.codex.blacklight.client;',
   '',
   '// Generated with textures/gui/skill_art.png by tools/build_skill_art.cjs.',
   '// Keys are stable server IDs, not localized strings. Level aliases share one silhouette.',
   'final class SkillArtIndex {',
   '    private SkillArtIndex() {}',
   '    static final int CELL = '+cell+', COLUMNS = '+cols+', ROWS = '+rows+', COUNT = '+tiles.length+';',
   '    static final int MODEL_CELL = '+modelSize+', MODEL_COLUMNS = '+modelCols+', MODEL_COUNT = '+models.length+';',
   '',
   '    static int slot(String id) {',
   '        if (id == null) return -1;',
   '        return switch (id) {',
   ...ordered.map(({keys},i)=>'            case '+keys.map(k=>JSON.stringify(k)).join(', ')+' -> '+i+';'),
   '            default -> -1;',
   '        };',
   '    }',
   '}',''
 ];
 const dir=testing ? proof : path.resolve(__dirname,'../src/main/java/com/codex/blacklight/client');
 fs.mkdirSync(dir,{recursive:true});
 fs.writeFileSync(path.join(dir,'SkillArtIndex.java'),java.join('\n'));
}

const testing=mode!=='--pack';
function cleanAlphas(pixels,palette){
 for(let i=0;i<pixels.length;i+=4){
   if(pixels[i+3]<105) {pixels.fill(0,i,i+4);continue;}
   if(palette){
     const colour=palette[closest(palette,pixels,i)];
     pixels[i]=colour[0];pixels[i+1]=colour[1];pixels[i+2]=colour[2];
   }
   pixels[i+3]=255;
 }
 return pixels;
}
async function pack(srcFile,out,keys,columns,size,colors,flat){
 const source=readModel(srcFile+'.png');
 if(Object.keys(JSON.parse(fs.readFileSync(readModel(srcFile+'.json')))).join(' ')!==keys.join(' '))throw Error('Stale render: '+source);
 const w=size*columns,h=size*keys.length/columns;
 const buf=await sharp(source).resize(w,h,{fit:'fill'}).ensureAlpha().raw().toBuffer();
 const ramp=rgb(['#16141e','#35313c','#646369','#9d9696','#c8bcb3','#fff0da','#60252b','#a22a29','#e7442e','#ff7852','#ffbc70','#224062','#478daf','#8eeeff','#855247']);
 cleanAlphas(buf,flat?ramp:null);
 const file=path.join(out,srcFile==='models'?'power_models.png':'skill_art.png');
 const result=await sharp(buf,{raw:{width:w,height:h,channels:4}}).png({palette:true,colours:colors,compressionLevel:9,effort:10,dither:0}).toFile(file);
 console.log(file+' '+result.size);
}
async function storeArtwork(){
 fs.mkdirSync(proof,{recursive:true});
 const dir=testing?proof:path.resolve(__dirname,'../src/main/resources/assets/blacklight/textures/gui');
 fs.mkdirSync(dir,{recursive:true});
 if(mode==='--colour-study'){
   await pack('models',dir,models,modelCols,modelSize,64,false);
   await pack('relief',dir,other.map(t=>t.keys[0]),cols,cell,16,true);
 }else{
   const {art,sheet}=require('./skill_silhouettes.cjs');
   const missing=ordered.map(t=>t.keys[0]).filter(k=>!art[k]);
   if(missing.length||Object.keys(art).length!==ordered.length)throw Error('Mismatched silhouette registry: '+missing.join(','));
   const paths=['power_models.png','skill_art.png'].map(n=>path.join(dir,n));
   const main=await sheet(models,modelCols,modelSize,paths[0]);
   const rest=await sheet(other.map(t=>t.keys[0]),cols,cell,paths[1]);
   const sizes=paths.map(name=>fs.statSync(name).size);
   console.log('Silhouettes: '+main.length+' + '+rest.length+', atlas bytes '+sizes.join(' + '));
 }
 emitIndex();
 fs.writeFileSync(path.join(proof,'inventory.json'),JSON.stringify({modelSize,modelCols,modelCount:models.length,cols,cell,rows,icons:ordered.map(t=>t.keys)},null,1));
}
if (!proof || !['--profiles','--pack','--proof','--colour-study'].includes(mode))throw Error('Expected --proof|--pack|--profiles|--colour-study <workdir>');
(mode==='--profiles'?templates():storeArtwork()).catch(e=>{console.error(e);process.exitCode=1;});
