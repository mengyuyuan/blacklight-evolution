'use strict';
// Original silhouette art. One 32-unit work area per object. The two inks
// are opaque material and empty space. Lighting is supplied by the screen.
const sharp = require('sharp');
const W='#fff', K='#000';
// Paths, erasers, lines and transformed groups use SVG authoring units.
const P=(d,c=W,edge='none',w=0)=>'<path d="'+d+'" fill="'+c+'" stroke="'+edge+'" stroke-width="'+w+'"/>';
const A=(d,e=0)=>P(d,W,e?K:'none',e);
const C=d=>P(d,K);
const L=(d,w=1.5,c=K)=>P(d,'none',c,w);
const R=(x,y,w,h,c=W)=>'<rect x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" fill="'+c+'"/>';
const G=(v,x=0,y=0,s=1,ang=0)=>'<g transform="translate('+x+' '+y+') rotate('+ang+') scale('+s+')">'+v+'</g>';
const put=(v,x=16,y=16,s=1,a=0)=>G(G(v,-16,-16),x,y,s,a);
const flip=v=>'<g transform="translate(32 0) scale(-1 1)">'+v+'</g>';
const pair=v=>v+flip(v);
const repeat=(n,fn)=>Array.from({length:n},(_,i)=>fn(i)).join('');
const D=(x,y,r,c=W)=>G(P('M0 -1L1 0L0 1L-1 0Z',c),x,y,r);
const plus=(x,y,r=4,c=W)=>R(x-r,y-r*.34,r*2,.68*r,c)+R(x-r*.34,y-r,.68*r,2*r,c);
const dot=(x,y,r,c=W)=>R(x-r,y-r,2*r,2*r,c);
const shine=(x,y,s=1,c=W)=>G(P('M-1 -5H1V-2H2V-1H5V1H2V2H1V5H-1V2H-2V1H-5V-1H-2V-2H-1Z',c),x,y,s);
const solid=(x,y,w,h,t=1.6)=>R(x-t,y-t,w+2*t,h+2*t,K)+R(x,y,w,h);
const eight=(x,y,r,c=W)=>G(P('M-2 -5H2L5 -2V2L2 5H-2L-5 2V-2Z',c),x,y,r/5);
const ring=(x,y,r,width=2)=>eight(x,y,r)+eight(x,y,r-width,K);
// An oblique rectangular block with two open seams. The white faces touch
// at the ends so the bounding shape survives the small tutorial size.
function block(x,y,w,h,d=3,border=0) {
 const shape=A('M0 0L'+d+' '+(-d)+'H'+(w+d)+'V'+(h-d)+'L'+w+' '+h+'H0Z',border);
 const edge=L('M1 0H'+w+'L'+(w+d-.5)+' '+(-d+.5)+'M'+w+' 0V'+(h-1),1.3);
 return G(shape+edge,x,y);
}
const art=Object.create(null);
function glyph(id,ink) {
 if(art[id]||!ink||ink.includes('NaN')||ink.includes('undefined')) throw Error('Invalid skill drawing '+id);
 art[id]=ink;
}

// Z · Weapons. Chunky player forearms provide the shared unit of scale.
const hand=A('M2 3H13L20 8L30 27H18L11 22Z')+L('M2 3L9 8H20M9 8L18 27M8 16L15 21H27',1.65);
const claws=A('M3 26L8 16L13 13L21 15L23 19L19 25H16L12 32H7Z')+
 A('M7 18L6 10L9 3L12 1L10 9L11 14L10 19Z',1.25)+
 A('M12 15L14 6L18 2L22 0L18 6L16 15Z',1.2)+
 A('M17 16L22 7L27 5H31L25 9L20 17Z',1.3)+
 A('M20 19L26 14H30L33 16L28 17L23 21Z',1.2)+
 L('M5 24L14 27M9 19L15 22L20 20',1.6)+C('M6 31L10 27H12L8 31Z');
const blade=A('M0 27L4 21V17H9L19 7H22V5H26V3L33 1L31 8H29V12H27V15L16 26H12L7 32Z')+
 C('M9 23L21 11H23L28 6L25 12L14 23Z')+L('M4 21L11 28',1.9);
const hammer=A('M1 8L9 2H27L32 7V19L25 24H21L18 31H7L9 24H5L1 20Z')+
 L('M2 8H24L29 4M24 8V23M8.8 8V17M16.4 8V17M2 17H24L31 12M7 24L21 24',1.65)+C('M12 26H16L15 30H11Z');
const whip=A('M5 31L4 23L8 20H13L16 22H22L27 18V15L25 13H7L2 10V5L8 1H23L18 5H10L6 7L9 9H26L31 13V20L24 26H16L13 31Z')+
 C('M8 27L13 24L15 26L10 29Z')+L('M16 21V27M24 20L27 24M26 15L32 13M12 8V14',1.4);
const flex=A('M1 20L4 10L2 6L5 1H13L15 6L11 11L10 18L15 13H20L23 16V14L28 13L32 17V25L28 28H24L22 30H6L1 25Z')+
 L('M3 9L9 10H12M3 6H11L13 3M10 13L8 21L12 18M24 16V20L21 23H16M23 24L24 29',1.6)+
 C('M5 22V25H11L6 23Z');
const spikes=A('M3 21H8L14 24H18L24 21H29V25L19 30H13L3 25Z')+
 pair(A('M13 22L8 7V2L14 9L15 16V22ZM9 20L1 10V7L8 12L12 21ZM6 19L-1 16V19L3 22H7Z'))+
 R(15,18,2,11)+C('M7 24L13 26V28L7 26Z')+flip(C('M7 24L13 26V28L7 26Z'));
const tendrils=A('M11 32L10 26H15L14 23L11 20H6L1 15V9L5 5H9L11 8L7 7L4 10V14L8 17H12L8 12V7L14 1H20L23 4H17L12 9V12L15 16L17 20L19 15L18 10L22 6H27L30 10V12L26 9H23L21 11L22 16L20 21H24L28 17L27 14L32 16V20L26 24H22L19 27V32Z')+
 L('M10 26L18 28L22 25',1.6);
glyph('claws',claws);
glyph('blade',blade);
glyph('hammerfists',hammer);
glyph('whipfist',whip);
glyph('muscle_mass',flex);
glyph('none',hand);
glyph('backspines',spikes);
glyph('tendrils',tendrils);

// Z + Tab · A tall shield, a broad chestplate, two distinct eyes,
// swept wings and a cuboid lens. The empty interiors are part of the mark.
const shield=A('M16 1L30 6V17L27 23L21 29L16 32L11 29L5 23L2 17V6Z')+
 C('M5 8L16 4L27 8V16L24 22L16 28L8 22L5 16Z')+
 A('M7 10L15 7V24L10 20L7 15ZM17 7L25 10V15L22 20L17 24Z');
const armor=A('M0 5L8 1H12V4L16 7L20 4V1H24L32 5V16H27V29H5V16H0Z')+
 L('M1 12L6 14L8 5M31 12L26 14L24 5M6 16L16 20L26 16M6 22L16 26L26 22',1.85)+C('M15 9H17V16H15Z');
const eye=A('M0 15L7 8H10V6H22V8H25L32 15V17L25 24H22V26H10V24H7L0 17Z')+
 C('M3 16L9 10L10 12V20L9 22ZM29 16L23 10L22 12V20L23 22Z');
const thermal=eye+D(16,16,5.5,K)+R(14.5,13,3,6)+pair(A('M5 7L4 4L6 1L8 4L7 7ZM10 3V-1L13 -3V2L12 4H10Z'))+R(15,-3,2,7);
const infected=eye+C('M13 8L19 8V12H21V20H19V24H13V20H11V12H13Z')+D(16,16,3.5)+
 pair(A('M3 11L0 3L7 8ZM11 7L8 1L14 5ZM9 24L4 32H8L12 24ZM3 22L1 27L7 23Z'))+R(15,25,2,6);
const wings=pair(A('M15 15L7 10L2 2H0V13L7 17L14 21ZM1 16L12 22V26L5 23ZM6 25L13 28V31H10Z'))+D(16,25,3.4);
const gaze=A('M2 6L12 0H30V23L20 30H2Z')+C('M4 8H19V27H4ZM7 6L13 2H25L19 6ZM22 8L28 4V21L22 25Z')+
 D(11.5,17.5,6.9)+R(10.5,14,2,7,K)+R(24,10,2,9);
glyph('shield',shield);
glyph('armor',armor);
glyph('thermal_vision',thermal);
glyph('infected_vision',infected);
glyph('sovereign_wings',wings);
glyph('gaze_vacuole',gaze);

// Movement uses a solid cube as the head and straight, independently posed limbs.
const head=(x,y,w=8,a=0)=>G(R(-4,-4,8,8),x,y,w/8,a);
const jump=head(18,5,8,8)+
 A('M12 9L21 11L20 17H26V26H22V21H16L12 27L5 24L7 20L11 22L13 17L8 15L5 18L2 15L7 10L12 12ZM22 12L26 2L30 3L27 14H22Z')+
 R(12,28,2,4)+R(17,25,2,6);
const run=head(23,6,8,20)+
 A('M11 9L16 8L26 14L30 11L32 14L27 19L22 17L19 20L25 22L28 29L24 31L21 25L15 23L10 29H2V25H8L16 14L12 13L10 17L6 16Z')+
 R(3,4,12,2)+R(0,10,7,2)+R(0,20,10,2);
const climb=R(26,0,6,9)+R(26,11,6,10)+R(26,23,6,9)+head(17,8,8,-8)+
 A('M14 14L19 13L20 17H24V24H20V21H17L15 26L21 28L20 32L9 29L11 23L11 16L6 20L3 16L9 11ZM21 2L25 0V12H21Z')+R(5,23,2,5);
const glide=head(16,10,8)+A('M10 15H22L20 22H12Z')+R(12,24,3,5)+R(17,24,3,5)+
 pair(A('M10 8V13L-1 10V5ZM9 15V23L4 20V18H2V15H0V12Z'));
const dash=head(24,11,8,14)+
 A('M8 12H17L19 15L23 17L31 16L32 20L21 22L16 20L7 24H0L1 20L9 18L12 16H5Z')+
 A('M1 5H14L18 9H8ZM0 27H11L6 29H0ZM0 12H5V14H0Z');
const flight=head(16,5,8)+R(12,11,8,10)+R(12,22,3,6)+R(17,22,3,6)+
 pair(A('M10 9L4 15L0 28L7 21L10 17ZM7 24L5 31L10 26V21Z'))+R(15,30,2,4);
const mask=A('M5 5H9V2H23V5H27V10H30V22H26V26H22V30H10V26H6V22H2V10H5Z')+
 C('M7 8H25V19L16 24L7 19Z')+R(9,13,5,2)+R(18,13,5,2);
const face=R(5,5,22,22)+C('M7 9H12V12H19V9H25V22H22V25H10V22H7Z')+R(9,15,5,3)+R(18,15,5,3)+R(13,22,6,2);
const disguise=put(mask,11,13,.73)+R(12,10,20,22,K)+put(face,22,22,.88);
const mass=block(1,8,21,21,7)+C('M12 10L18 20V24L15 27H9L6 24V20Z')+L('M8.5 21V23H11',1.5,W);
const parry=pair(A('M1 9L6 6L14 12V26L10 29L3 24L1 18Z')+
 L('M4 12L11 16V23M4 17L9 20',1.6)+A('M4 8L2 0L8 6ZM8 6V0L13 9Z'))+shine(16,6,.8);
glyph('biomass',mass);
glyph('heller_shield_parry',parry);
glyph('jump_1',jump);
glyph('sprint_1',run);
glyph('wall_1',climb);
glyph('glide_1',glide);
glyph('air_dash_plus',dash);
glyph('wing_speed_1',flight);
glyph('mode',mask);
glyph('disguise',disguise);

// Ability details. Repeated constructs (plus, double angle and orbit) carry
// the same meaning whenever they appear.
const heart=A('M1 6H5V3H12V6H14V8H18V6H20V3H27V6H31V16H28V20H24V24H20V28H18V30H14V28H12V24H8V20H4V16H1Z');
const bolt=A('M16 0H27L19 11H27L7 32L12 18H4Z');
const burst=A('M1 24L5 23L0 13L9 19L7 9L14 16L18 7L19 17L29 10L25 19L33 16L29 23L25 26H7Z');
const ground=R(0,28,32,3);
const bracket=pair(A('M0 11V3H9V6H3V11ZM0 21V29H9V26H3V21Z'));
const chevron=A('M8 6L19 16L8 26H14L25 16L14 6Z');
const speed=R(0,9,13,2)+R(4,15,11,2)+R(0,21,11,2);
const shard=A('M3 25L20 8L31 2L25 13L8 30V26Z');
const thorns=A('M1 12L9 21V26H5ZM11 26L13 10L19 0L18 13L20 26ZM23 26L24 18L31 10L27 26Z');
const wipe=A('M0 27L12 11L19 7L9 18ZM9 29L23 7L29 4L18 22ZM20 28L28 13L33 10L26 24Z');
const grab=A('M2 16V10H6V14H8V3H12V11H14V1H18V11H20V3H24V14H26V7H30V19L25 25V31H10V25Z')+
 D(16,18,6,K)+D(16,18,2.6);
const target=bracket+ring(16,16,9,2.6)+plus(16,16,4);
const sBorer=put(shield,21,16,.76,11)+A('M0 6H10L14 10H3ZM0 14H9V18H3ZM3 22H12L9 26H0Z');
const core=heart+C('M3 11H10L13 17L16 9H19L22 14H30V17H20L18 14L15 22H12L9 14H3Z');
const lockPlus=plus(26,6,7,K)+plus(26,6,5,W);
const diver=G(head(0,0,8,45)+A('M-5 -6H5L6 -13L2 -17V-26H-2V-17L-6 -13ZM-7 -13L-11 -17L-10 -5L-7 -3ZM7 -13L11 -17L10 -5L7 -3Z'),16,21);
const rain=repeat(3,i=>put(shard,7+8*i,9+6*i,.69));
const seed=D(16,16,10)+D(16,16,6,K)+D(16,16,3);
glyph('grab',grab);
glyph('target_lock',target);
glyph('groundspike',thorns+ground+dot(7,11,1.4)+D(24,8,2)+dot(2,23,1.2));
glyph('range',put(wipe,10,16,.8)+put(chevron,24,16,1));
glyph('damage',wipe+shine(6,7,1.1)+dot(3,14,1));
glyph('dashing_slice',put(run,12,12,.68)+L('M0 30L22 19L32 10',5.6)+A('M0 30L24 18L33 10L28 21L14 28Z'));
glyph('pounce',head(21,9,8,8)+A('M1 9L5 5L15 9V13L20 16L29 12L32 16L20 21L12 17L4 21L1 18L10 13L10 10ZM2 27L16 21L12 26L2 30Z'));
glyph('reach_1',speed+put(chevron,16,16,1)+put(chevron,24,16,1));
glyph('block_throw_1',block(14,7,12,12,5)+A('M0 26L11 13V19L6 26ZM7 30L15 21H21L12 30ZM17 31L24 21H28L22 31Z'));
glyph('shield_borer',sBorer);
glyph('shield_borer_boost_1',put(sBorer,14,18,.9)+lockPlus);
glyph('kinetic_reflection',put(shield,9,19,.63,-18)+L('M0 0L16 11L28 4',3.5,W)+A('M21 2L32 0L29 10Z'));
glyph('critical_mass',core);
glyph('critical_mass_boost_1',put(core,13,19,.87)+lockPlus);
glyph('adrenaline_surge',heart+P('M16 8H24L18 14H23L11 27L14 18H9Z',K));
glyph('bulletdive_drop',diver+ground+pair(A('M1 17L5 22L7 27L2 24Z')));
glyph('groundspike_graveyard',pair(A('M-2 12L3 18L5 26H1ZM4 5L10 12L12 24H7Z'))+A('M13 22L15 0H17L19 22ZM1 29H8V27H14V25H18V27H24V29H31V32H1Z'));
glyph('tendril_barrage',G(repeat(6,i=>G(A('M-2 -2L-3 -10L2 -15L5 -14L1 -10L1 -4Z'),0,0,1,60*i)),16,16)+D(16,16,6)+D(16,16,2.8,K));
glyph('critical_pain',seed+pair(A('M0 14L8 7V11L4 14V18L8 21V25L0 18Z'))+R(14,0,4,5)+R(14,27,4,5));
glyph('bio_bomb',eight(14,18,12)+G(plus(0,0,7,K),14,18,1,45)+R(14,4,6,4)+L('M17 5L22 1',2.7,W)+shine(27,5,1)+dot(30,12,1));
glyph('quill_relay_1',rain);
glyph('quill_wedge_1',put(shard,17,15,1)+A('M3 28H12L19 26L26 18L22 27L17 30H4Z'));
glyph('quill_reach',bracket+put(shard,16,16,.69));
glyph('quill_harvest',put(shard,21,10,.72)+put(grab,9,23,.6,-10));
glyph('quill_orbit',ring(16,16,14,2)+G(R(-3,-22,6,44,K),16,16,1,43)+put(shard,16,16,1.1)+dot(4,9,2)+dot(28,23,2));
glyph('vitality',heart+plus(16,14,6,K));

// Biology and the repeatable evolution tree.
const percent=dot(11,11,2.5)+dot(21,21,2.5)+L('M9 23L23 9',3,W);
const regen=L('M3 18V11L10 4H22L29 11V20L22 27H9',3.4,W)+A('M0 27L12 21V33Z')+plus(16,15,7);
const swallow=pair(A('M0 6L7 9V13L2 16L7 19V23L0 26ZM11 1H14V8L9 6Z'))+D(16,16,8)+D(16,16,3,K)+R(13,25,6,6);
const genes=pair(A('M4 0H9L11 6L17 13L14 16L6 8ZM4 32L7 24L14 17L17 20L11 26L9 32Z'))+
 R(10,1,12,2)+R(12,6,8,2)+R(10,29,12,2)+R(12,24,8,2);
const jaw=pair(A('M16 1H8L2 7V17H6V13L9 18L12 11L15 15H16ZM1 20L8 26L10 19L14 26H16V31H9L3 26Z'));
const crest=pair(A('M2 3L7 10L10 11L8 0L15 9V20L11 18L6 14L3 15L0 12ZM5 17L12 21H15V29L11 31L9 26H6Z'));
const shells=pair(A('M16 0L1 6L4 12L16 16ZM2 14L16 19V24L5 20ZM5 23L16 27V32L8 29Z'))+L('M16 6V31',1.5);
const sinew=A('M1 29L7 20L9 13L16 7L23 5L29 0L32 3L27 10L25 17L19 23L11 25L5 32Z')+L('M6 28L23 8M12 25L26 10',1.7);
const tentacle=A('M4 31L8 22L18 21L25 17L26 9L22 5L16 6L12 10L13 14L17 15L21 11L20 8L24 10L23 15L18 19H12L7 14V8L14 2L23 1L31 8L30 19L23 26L14 28L12 32Z')+dot(3,19,1.8)+D(6,23,1.4);
const blob=A('M2 11L9 3H30V23L22 31H2Z')+L('M4 11H22V29M22 11L29 4',1.7)+dot(7,18,2,K)+dot(17,18,2,K)+R(10,22,4,4,K);
const infinity=A('M0 24L4 20H10L15 24H17L22 20H28L32 24V28L28 32H22L17 28H15L10 32H4L0 28Z')+
 C('M4 25L6 23H9L13 26L9 29H6L4 27ZM28 25L26 23H23L19 26L23 29H26L28 27Z');
const endless=v=>put(v,16,8,.64)+R(0,18,32,14,K)+infinity;
glyph('regeneration',regen);
glyph('assimilation',swallow);
glyph('adaptation',put(genes,16,16,.93,26));
glyph('adaptation_percent',bracket+percent);
glyph('tissue_regeneration',put(genes,11,16,.94)+plus(24,12,8,K)+plus(24,12,6));
glyph('tissue_regeneration_percent',put(regen,11,11,.76)+R(15,15,19,19,K)+put(percent,24,24,1));
glyph('slime_size_1',put(blob,12,20,.72)+A('M18 1H31V14H27V8L20 15L17 12L24 5H18Z'));
glyph('slime_decay_1',put(blob,13,14,.82)+A('M16 19H30V26L23 33L16 26Z',2)+L('M19 23L22 26L27 21',1.7));
glyph('slime_mobility_1',speed+put(blob,20,16,.72,8));
glyph('organ_muscle',sinew);
glyph('organ_carapace',shells);
glyph('organ_jaw',jaw);
glyph('organ_grasp',tentacle);
glyph('organ_crest',crest);
glyph('infinite_vitality',endless(heart));
glyph('infinite_strength',endless(hammer));
glyph('infinite_skill_power',endless(bolt));
glyph('infinite_resilience',endless(shield));
glyph('infinite_recovery',endless(plus(16,16,13)));
glyph('infinite_mobility',endless(run));
glyph('infinite_biomass_consumption',endless(mass));
glyph('infinite_quill_swarm',endless(thorns));
glyph('infinite_quill_duration',endless(ring(16,16,15,4)+L('M15 3V16L22 20',4,W)));

// Manual actions. The silhouette is readable even without a text label.
const arcDial=ring(16,16,15,4)+ring(16,16,6,3)+G(repeat(8,i=>G(R(-1,-13,2,8),0,0,1,45*i)),16,16);
const skid=R(0,15,8,2)+R(2,22,7,2)+R(0,29,15,2);
const arrow=A('M1 13H19V6L31 16L19 26V19H1Z');
const chunk=block(2,9,21,21,7);
const starImpact=A('M2 16L10 18L2 9L13 15L16 3L19 15L30 9L22 18L30 16L24 24L30 27H2L8 24Z');
const hoof=A('M2 4L8 10L14 11V20H18V11L24 10L30 4V14L26 16V25L21 31H11L6 25V16L2 14Z')+
 C('M8 15L14 18V21L8 19ZM24 15L18 18V21L24 19ZM10 23H22V28H10Z')+R(12,24,2,3)+R(18,24,2,3);
const stomp=A('M2 2H16V13L27 16V22H1Z')+L('M3 12H15M3 18H24',1.55)+
 A('M3 24H14L10 30L9 27H5ZM19 24H29L25 27H22L21 31Z')+R(0,31,32,2);
const crush=pair(A('M0 10H9L13 14V25H5L0 21Z')+L('M0 14H8V22M1 18H7',1.7))+
 A('M13 14V9L9 6L13 7L16 0L19 7L23 6L19 10V14ZM14 26L16 21L18 26L23 30L17 29L15 32L12 30L8 31Z');
const payback=A('M0 9L8 1L16 9H10V15H16V21H5V9Z');
glyph('wheel',arcDial);
glyph('wheel_page',put(arcDial,11,14,.7)+R(12,15,20,16,K)+put(arrow,22,23,.69));
glyph('dodge',head(24,13,7,28)+skid+A('M9 11L13 8L21 16L17 22H24L30 28H19L12 25H4V20H11L15 17Z'));
glyph('walking',put(run,19,16,.84)+put(seed,6,10,.61)+L('M4 17L11 23',2.5,W));
glyph('grab_throw',put(grab,10,22,.66,-21)+G(head(0,0,8,18),24,5)+L('M16 13L23 12M18 17H27',1.8,W));
glyph('whip_grab',head(6,5,8)+A('M0 10L6 14H23V18H4L0 14ZM17 10H27L31 14V23L25 28H18V33L7 26L18 20V24H24L27 21V15L25 13H17Z'));
glyph('heavy',put(hammer,14,12,.79,23)+G(put(burst,16,23,1),0,0)+L('M2 23H26',1.7)+ground);
glyph('rake',put(mask,16,16,.93)+L('M2 27L21 1M10 31L30 5M21 30L31 17',4.8)+put(wipe,16,17,1.07));
glyph('flurry',head(16,14,9)+pair(A('M14 31H7L3 24V18L0 11L4 5H10V0L14 4L10 8H6L4 11L8 17V23Z'))+D(16,24,4));
glyph('stomp',stomp);
glyph('held_slam',head(8,6,8,-14)+A('M11 12H19V5H24V17H15V28H10V18H5V13ZM23 20L32 24L28 29V26L21 24Z')+ground);
glyph('block_slam',put(chunk,17,13,.84)+A('M2 16L7 26H22L31 19L27 30H5Z')+dot(1,12,1.5)+dot(31,14,1.5));
glyph('species',hoof);
glyph('blade_dash',speed+put(blade,20,16,.9,17));
glyph('hammer_slam',G(put(hammer,16,10,.72,0),0,0)+A('M0 14L8 22L16 26L23 22L32 14L28 24L16 31L4 24Z'));
glyph('muscle_special',head(13,4,8)+A('M5 11L10 9H18L24 13L21 16L17 14L16 18L23 17L25 22H19L20 27L16 28L14 23L10 32L5 30L10 19L11 13L7 16L3 15Z')+shine(28,11,.86));
glyph('whip_stab',R(0,22,8,8)+A('M9 20L13 15H19L27 7L22 6L32 0L31 11L28 10L21 19H15L11 23Z')+L('M1 14H9M4 9H18',2,W));
glyph('net',ring(16,16,15,2.6)+ring(16,16,9,2.6)+G(repeat(6,i=>G(R(-1,-15,2,9),0,0,1,i*60)),16,16)+D(16,16,4));
glyph('quill_heavy',pair(A('M1 1L8 5L15 22H10L8 18H3L5 14Z'))+R(8,24,16,5)+R(12,30,8,2));
glyph('quill_link',put(shard,10,10,.57)+put(shard,21,21,.82)+A('M19 3H29V13L25 9V7H22Z'));
glyph('quill_mix',put(shard,16,16,.87)+flip(put(shard,16,16,.87))+shine(16,2,.8));
glyph('back_parry',put(shield,20,17,.82)+put(payback,5,13,.77)+shine(19,2,.8));
glyph('pound',ground+put(hand,10,11,.8,24)+pair(A('M1 20L11 25H5Z'))+shine(23,19,1.3));
glyph('clap',crush);
glyph('strike',put(hammer,10,17,.68,50)+A('M21 13L28 2L27 11L34 9L27 16L32 23L24 22L22 29L19 20L24 16Z'));

// Shape-shifted organ powers. Small props communicate the organ's action.
const drop=A('M16 0L26 15V25L20 31H12L6 25V15Z')+C('M9 19H12V23H16V27H12L9 24Z');
const flame=A('M9 30L3 24V16L8 10V16L12 13L15 1L22 7V16L27 11L30 20L27 26L22 30Z')+
 C('M13 30L10 24L16 15L21 24L19 30Z');
const waves=A('M17 7L25 13V19L17 25V21L21 17V15L17 11ZM22 1L33 10V22L22 31V27L29 20V12L22 5Z');
const horns=pair(A('M0 1L6 11L11 13H16V28H8L6 22V17L1 12Z')+C('M8 16L14 18V21L10 20Z'));
const web=ring(16,16,14,2)+ring(16,16,7,2)+L('M16 0V32M0 16H32M5 5L27 27M5 27L27 5',2,W);
const paw=eight(16,22,8)+A('M8 19L13 25L10 30H6L3 26ZM24 19L19 25L22 30H26L29 26Z')+
 pair(A('M0 6L6 8L7 16H2ZM8 0L14 3V12H9Z'));
const tongue=A('M0 7L11 11L15 16L11 21L0 25V19L7 16L0 13Z')+
 R(12,14,16,4)+A('M21 14L26 8L32 11V21L26 24L21 18H24L28 20V12L24 14Z');
const spiral=A('M5 1H23L31 9V24L24 31H8L0 23V9H4V21L10 27H22L27 22V11L21 5H5ZM8 9H21L24 12V20L20 24H12L8 20V15H12V19H19V13H8Z');
const arc=G(A('M20 0H31V10H27V6L22 11H17L24 4H20Z'),0,0);
const dye=put(drop,12,14,.77,30)+dot(28,6,3.1)+dot(25,14,2.3)+dot(27,23,1.6);
function organ(id,v){glyph('organ:'+id,v)}
organ('elastic_tendon',A('M3 26H12L7 19L17 9L21 13L14 20L17 26H30V30H3Z')+arc+L('M2 13L5 10L8 13M2 20L5 17L8 20',2.4,W));
organ('olfactory_turbinate',put(paw,11,20,.74,20)+A('M9 3H15L20 7H25L30 3V8L26 11H19L15 7H9Z')+R(23,14,7,3));
organ('ramming_horn',put(horns,15,15,.92,-33)+A('M0 22H8L13 27H4ZM4 29H22V32H6Z'));
organ('patagial_wing',pair(A('M15 0L8 5L3 6L0 15H4L8 12V19L13 15H15Z'))+R(14,7,4,14)+A('M8 22H24L16 31Z'));
organ('caudal_propulsor',A('M1 3L9 5L16 15L23 5L31 3L29 11L24 16L19 18V22L24 26H30L26 31H21L13 24V18L6 15L2 10Z'));
organ('hydraulic_extensor',A('M8 11L16 3L24 11H19V17H13V11Z')+R(4,18,24,5)+R(8,25,5,4)+R(19,25,5,4)+R(3,30,26,2));
organ('cutting_blade',put(blade,15,11,.73,15)+A('M2 21L14 26L24 25L32 21L24 29L14 31L5 28Z'));
organ('dactyl_club',G(A('M9 0H24L29 6V13L23 18H8L4 12V6Z')+L('M5 8H29M9 13H24',2),0,1)+A('M2 14L8 20H24L30 14L27 23H6ZM3 26H29V30H3Z'));
organ('ballistic_tongue',tongue);
organ('cnidocyte_battery',A('M1 15V9L8 2H24L31 9V15L27 11H5Z')+pair(A('M5 14H10L8 20H11L2 30L5 23H2Z'))+put(bolt,16,23,.58));
organ('electric_organ',bolt+pair(A('M1 7H6L8 10H3ZM0 22H5V25H0Z')));
organ('quill_field',pair(put(shard,6,16,.78,-60))+put(shard,16,13,.88,-45)+R(5,28,22,3));
organ('venom_gland',dye+G(plus(0,0,5,K),11,14,1,45));
organ('corrosive_gland',put(drop,16,10,.57)+pair(D(4,16,3))+A('M0 22H8V25H11V27H19V25H22V22H32V31H0Z'));
organ('bipartite_reactor',put(flame,22,14,.7,34)+A('M0 28L8 12L9 20L16 25L6 30ZM0 9L6 5H11L8 9Z'));
organ('silk_gland',web);
organ('ink_sac',put(drop,15,14,.85)+dot(4,16,2)+D(27,19,3.5)+A('M1 28L9 25L17 28H23L28 25L32 29L25 31H4Z'));
organ('rolling_shield',spiral);
organ('chromatophore',eye+L('M2 29L30 3',7)+L('M2 29L30 3',3,W));
organ('echolocation',waves+put(seed,8,16,.67));
organ('blastema_niche',plus(16,11,9)+A('M0 17L11 21L16 28L21 21L32 17L26 27L16 32L5 27Z'));

// Mob presets. These are action marks rather than tiny portraits.
const ball=eight(16,16,12)+R(8,12,3,5,K)+R(11,9,5,3,K);
const bottle=A('M9 0H23V4H21V10L29 17V26L24 31H8L3 26V17L11 10V4H9Z')+
 C('M14 5H18V12L25 18L19 20L7 18L14 12Z')+dot(11,24,1.6,K)+dot(21,27,1.6,K);
const skull=A('M4 2H28L31 6V21H25V30H7V21H1V6Z')+
 R(5,10,8,6,K)+R(19,10,8,6,K)+R(12,23,2,7,K)+R(18,23,2,7,K);
const wing=pair(A('M16 12L5 4L0 1L2 15L8 18L10 24L16 20Z')+C('M4 8L11 13L10 16L5 13Z'));
const wavesBoth=put(waves,21,16,.83)+put(flip(waves),11,16,.83);
const wingDrop=wing+R(14,14,4,13)+D(16,26,5);
const hoofPrint=A('M3 0H10V17L13 21H19L22 17V0H29V20L21 29H11L3 20Z')+L('M0 6H12M21 6H31',2)+dot(7,12,1.3,K)+dot(25,12,1.3,K)+dot(16,25,1.4,K);
const cloud=eight(8,18,6)+eight(16,12,9)+eight(24,18,7)+R(7,19,19,6);
const beam=D(9,21,8)+D(9,21,4,K)+L('M14 16L28 5',4,W)+L('M17 22L31 11M9 12L23 1',1.8,W);
const clawMark=A('M1 25L10 8L15 6L7 21ZM9 28L17 7L23 3L17 22ZM20 24L26 7L31 3L28 18Z');
function preset(id,v){glyph('preset:'+id,v)}
preset('ghast_fireball',A('M0 30L4 18L9 16L9 11L17 9L23 19L20 26L14 24L9 30L10 25Z')+G(eight(0,0,11,K)+eight(0,0,8),22,10)+L('M1 31L12 20',2.6));
preset('blaze_volley',repeat(3,i=>put(ball,23-8*i,7+9*i,.49))+A('M2 5H14L9 10ZM18 22L29 17L27 22L31 23L17 27Z'));
preset('wither_skull',speed+put(skull,20,16,.75,10));
preset('witch_potion',put(bottle,14,17,.93,4)+shine(28,5,.7));
preset('llama_spit',A('M1 10L12 13L16 16L12 19L1 22L8 16Z')+D(21,9,3)+eight(26,19,5)+dot(16,24,2));
preset('snowball_volley',put(ball,20,12,.86)+put(ball,7,24,.52)+R(0,7,9,2)+R(3,12,5,2));
preset('shulker_bullet',put(chunk,21,9,.7)+L('M1 30H17V22H28V18',3,W)+D(5,18,3));
preset('breeze_wind',L('M2 9H20L23 5L20 1H15L13 5M0 15H28L31 11L28 7H26M3 21H20L23 25L19 29H15L13 26',3,W));
preset('warden_sonic_boom',wavesBoth+D(16,16,5)+D(16,16,2,K));
preset('dragon_breath',G(put(flame,12,21,.85,-136),0,0)+D(21,7,5)+D(28,13,3)+dot(29,3,2));
preset('dragon_dive',wingDrop);
preset('evoker_fangs',A('M0 10L5 13L9 21L13 11L18 9L14 25H3ZM16 20L20 12L23 16L28 6L32 4L28 21H19Z')+ground);
preset('evoker_vex',wing+R(10,3,12,10,K)+head(16,8,8)+D(16,26,4)+dot(16,16,1,K));
preset('creeper_blast',starImpact+eight(16,14,8,K)+D(16,14,5)+R(14,0,4,6)+ground);
preset('enderman_blink',A('M3 10H26V14H17L23 18H31V23H6V19H15L10 15H0Z')+R(9,5,23,2)+R(1,26,22,2)+shine(26,27,.8)+R(6,11,5,2,K)+R(22,20,5,2,K));
preset('guardian_beam',beam);
preset('squid_ink',cloud+R(6,26,3,4)+R(19,26,3,6)+D(28,6,3)+D(4,8,2));
preset('bee_sting',A('M1 8H9L15 13L25 7H31V15L26 19L21 16L17 21L14 23L2 31L9 21L4 16Z')+L('M7 19L13 25M11 14L18 21M15 12L21 17',2.2)+D(22,4,3));
preset('phantom_swoop',pair(A('M0 0L10 5L15 14V23L6 15V11L2 9Z'))+D(16,26,5)+D(16,26,2,K));
preset('dolphin_dash',A('M0 20L4 14L15 11L12 5L18 7L22 11L29 14L32 18L25 17L22 21L17 22L19 19H11L3 24L4 29L0 27Z')+L('M8 26H23M4 31H16',2,W));
preset('ravager_roar',wavesBoth+put(hoof,16,16,.55));
preset('golem_uppercut',put(hammer,11,19,.7,-21)+put(arrow,26,9,.64,-90)+R(24,21,2,7));
preset('horse_kick',A('M14 2H22L25 9H16ZM5 11H25L29 20L17 23L14 17H5Z')+L('M11 11V17M21 11L25 21',1.5)+shine(4,9,.88)+L('M18 27H28M22 31H32',2,W));
preset('horse_charge',speed+put(hoofPrint,21,16,.74,72));
preset('spider_web_leap',put(web,20,12,.76)+A('M0 21H5V27H11V32H0ZM0 14H4V18H0Z'));
preset('beast_pounce',speed+put(paw,20,16,.74,53));
preset('beast_gore',put(horns,16,16,1)+A('M12 5L16 0L20 5V10H12Z')+R(8,30,16,2));
preset('goat_ram',put(spiral,17,14,.84,90)+A('M3 17L10 24L18 26L21 29L17 32H8L1 22Z'));

// Evolved hosts. A family motif is paired with the actual attack direction.
const scythe=A('M2 27L14 16L18 8L12 6H3L12 1L23 4L29 10L32 21L28 17L22 13L14 24L8 31Z');
const egg=A('M12 1H20L28 14V25L23 31H9L4 25V14Z')+C('M7 14L16 7L25 14L16 23Z')+D(16,15,4);
const quake=A('M0 23H11L16 27L21 23H32V27H23L17 33L10 27H0Z');
const crack=C('M18 -1L12 14H17L12 30L23 11H17L21 0Z');
const stone=A('M4 10L15 1L27 4L32 19L22 30L6 26L0 21Z')+L('M2 13L17 16L27 5M17 16L21 28',2);
const coil=A('M2 5L12 1H22L29 8V14L22 20H11L8 23L12 28L2 25V20L8 15H20L24 12V9L20 6L11 8L5 13Z');
const insect=pair(A('M0 2L8 6L13 12L10 16L5 10ZM0 22L6 14L10 18L3 26ZM15 10L9 22L12 27H16V12Z'));
const pincer=pair(A('M3 0L7 8L12 5L9 15L15 19L10 25L1 17Z')+A('M6 27L16 20V24L10 32Z'));
const shout=wavesBoth+put(jaw,16,16,.48);
const palm=A('M2 18V8H6V13H8V2H12V11H14V0H18V11H20V3H24V13H26V7H30V19L23 27V32H11V27Z');
const root=A('M13 0H19V10L25 15V21L31 29H27L21 24V18L16 14L11 20V25L4 31L1 28L7 23V18L13 10Z')+R(14,20,4,12);
const orb=eight(16,16,11)+D(16,16,8,K)+D(16,16,4);
const crosshair=ring(16,16,11,2.5)+L('M16 1V10M16 22V31M1 16H10M22 16H31',3,W)+D(16,16,3);
const gun=A('M0 10H25V12H32V15H24L21 18H19L21 25H15L13 18H10L7 23H3L5 17H0ZM6 6H18V9H6Z');
preset('hunter_pounce',put(claws,18,12,.84,23)+R(0,23,10,2)+R(1,28,18,2));
preset('hunter_slam',put(clawMark,16,10,.75,170)+quake+pair(D(3,18,2)));
preset('supreme_spike',A('M14 24L12 11L16 0L20 11L18 24Z')+pair(A('M1 5L9 10L11 21L3 15L7 16Z'))+quake);
preset('supreme_charge',speed+put(crest,20,15,.8,36));
preset('supreme_devastator',put(burst,16,15,1)+put(bolt,16,11,.7)+quake);
preset('supreme_throw',put(stone,21,10,.66)+A('M4 12V24H21V29H0V14ZM9 16L16 19H9Z'));
preset('goliath_eruption',put(stone,16,11,.84)+crack+ground+dot(1,4,1.5)+dot(31,23,1.5));
preset('goliath_charge',speed+put(hoof,21,16,.73,24));
preset('juggernaut_charge',put(shells,20,16,.78,76)+A('M0 4L10 10V21L0 28L4 16Z'));
preset('juggernaut_hammer',pair(block(1,9,10,14,3,0))+quake+L('M8 2H24M10 5H22',1.7,W));
preset('hydra_lash',coil+L('M13 30H28M18 25H31',2,W));
preset('reaver_cross_slash',pair(put(scythe,16,16,1))+D(16,19,3,K));
preset('reaver_pounce',speed+put(scythe,21,16,.74,21));
preset('broodmother_spore_burst',put(egg,16,18,.8)+pair(dot(4,8,2.3)+D(8,2,2)+dot(3,26,1.5)));
preset('broodmother_cocoon_toss',speed+put(egg,22,16,.84,35));
preset('amalgam_seismic_slam',pair(put(palm,8,11,.49,170))+quake);
preset('amalgam_tendril_yank',put(tentacle,22,12,.76)+put(arrow,9,25,.57,180));
preset('swarmer_leap',put(insect,18,14,.78,35)+R(0,18,5,3)+L('M0 28L12 23',3,W));
preset('evolved_surge',put(mask,14,16,.78)+L('M26 5L15 17H22L11 30',5)+put(bolt,24,16,.93));
preset('spider_pincer_scissors',pincer);
preset('spider_pain_beam',put(eye,11,19,.65)+L('M17 14L32 4M19 21L32 11',3,W)+D(25,25,4));
preset('spider_leg_spikes',pair(A('M0 29L3 9L11 3L15 25L9 11L7 14L4 29Z'))+dot(16,3,2)+R(11,28,10,3));
preset('spider_flesh_volley',repeat(3,i=>put(egg,6+10*i,14-3*i,.44,21))+L('M1 30L5 24M10 28L14 22M19 26L23 20',2.4,W));
preset('spider_heavy_stamp',put(insect,16,12,.84,180)+quake);
preset('spider_devour_swallow',put(jaw,16,16,1.1)+D(16,19,4));
preset('goddess_palm_combo',speed+put(palm,21,16,.75,9)+D(19,17,4,K));
preset('goddess_gaze_vacuole',gaze+L('M18 1L12 13L16 17L9 32',3.1)+dot(1,3,1.8));
preset('goddess_needle_rain',repeat(4,i=>G(A('M-2 0H2V16L0 24L-2 16Z'),9+7*i,i%2?1:6,1,16)));
preset('goddess_blood_surf',A('M0 26L8 20L14 7L19 3H27L32 11L25 9L21 11L20 16L24 22H30L25 26H18L14 21L11 26Z')+R(1,28,29,3)+D(5,11,3));
preset('goddess_spike_field',put(thorns,16,15,.74)+pair(A('M0 11L5 16V25L0 21Z'))+ground+D(16,5,3.4));
preset('goddess_sonic_cry',shout);
preset('greene_tendril_sweep',put(tendrils,13,10,.73,-22)+A('M0 25L9 28L20 26L31 16L27 25L17 31H4Z'));
preset('greene_orbs',put(orb,16,9,.79)+pair(put(orb,6,24,.56)));
preset('greene_boulder_barrage',put(stone,10,11,.67)+put(stone,24,21,.48)+R(0,22,9,2)+R(4,26,11,2)+R(0,30,13,2));
preset('greene_howl',wavesBoth+put(crest,16,16,.52)+D(16,26,3));
preset('greene_feeding_roots',put(root,16,21,.8)+put(heart,16,7,.45)+pair(dot(4,16,2)));
preset('greene_brood_call',put(egg,16,17,.81)+pair(A('M0 6L5 3H8L4 8V18H0ZM1 23H5V29H1Z')));
preset('mod_acid_spit',speed+put(drop,21,16,.89,62)+dot(6,26,2));
preset('mod_sonic_shriek',put(jaw,7,16,.55)+waves);
preset('mod_spine_volley',A('M0 10L24 5L30 8L23 11ZM0 16L26 13L33 16L26 19ZM0 22L23 21L30 24L24 27Z'));
preset('mod_colossus_slam',put(hammer,16,10,.79)+quake+pair(dot(2,17,1.8)));
preset('recon_mark',crosshair);
preset('trooper_strike',gun);
preset('heavy_strike',A('M0 6H25V9H32V15H25V19H16L10 23V18H4V14H0Z')+L('M6 7V16M20 7V17M25 12H32',2)+R(12,21,8,7)+R(0,22,6,5));

// Common settings and fallbacks for dynamically contributed capabilities.
const sun=G(repeat(8,i=>G(R(-1.6,-16,3.2,5),0,0,1,45*i)),16,16)+eight(16,16,8);
const camera=A('M1 8H9L12 4H20L23 8H31V27H1Z')+eight(16,17,8,K)+eight(16,17,5)+dot(27,11,1.5,K);
const clapboard=R(1,12,30,16)+A('M1 6L29 1L30 8L2 11Z')+
 L('M5 4L12 10M14 2L21 8M23 0L30 6',2.6)+C('M13 15L22 20L13 25Z');
const mutedBlock=put(chunk,22,20,.62)+G(plus(0,0,6,K),22,21,1,45);
const satchel=A('M4 9H10V3H22V9H28V25H22V30H10V25H4Z')+R(12,6,8,3,K)+plus(16,17,5,K);
const sliders=repeat(3,i=>{const y=5+11*i,x=i===1?23:10;return R(1,y-1,30,3)+dot(x,y,4.6)+dot(x,y,2,K)});
const book=pair(A('M1 3H10L15 6V29L9 26H1Z')+R(4,10,8,2,K)+R(4,15,8,2,K)+R(4,20,5,2,K));
const speaker=A('M0 12H6L15 4V28L6 20H0Z')+waves;
const crown=A('M1 7L10 14L16 3L22 14L31 7L27 24H5ZM5 27H27V31H5Z')+D(16,17,4,K);
glyph('outbreak_tuning',sliders);
glyph('sky_effects',put(sun,11,12,.77)+R(11,10,23,19,K)+put(cloud,22,21,.82));
glyph('bulletdive_blocks',put(diver,9,15,.79)+mutedBlock);
glyph('shield_borer_blocks',put(shield,10,12,.72)+mutedBlock);
glyph('prototype_item_pickup',G(put(arrow,16,10,.64,-90),0,0)+put(satchel,16,23,.68));
glyph('prototype_block_pickup',put(chunk,16,12,.76)+A('M0 18L8 24V27H24V24L32 18L30 31H2Z'));
glyph('infection_zones',A('M1 8L11 3L21 7L31 2V26L21 31L11 27L1 31Z')+L('M11 6V28M21 7V30',2)+D(16,16,9,K)+D(16,16,5));
glyph('wing_appearance',put(wings,14,18,.86)+shine(25,6,1.23));
glyph('outfit',A('M1 7L10 2L16 7L22 2L31 7V19H26V30H6V19H1Z')+C('M7 4L13 14L15 10V27H17V10L20 14L25 4H22L16 8L9 3Z')+R(8,22,5,3,K)+R(19,22,5,3,K));
glyph('cinematic_combat',clapboard);
glyph('cinematic_strength',repeat(4,i=>R(2+i*8,23-6*i,5,7+6*i))+shine(5,10,.9));
glyph('camera_preset',camera);
glyph('camera_shake',put(camera,16,16,.67,-12)+pair(L('M4 7L1 13L4 20L1 26',2.6,W)));
glyph('camera_fov',bracket+put(eye,16,16,.78)+R(14,14,4,4,K));
glyph('camera_execution',put(clapboard,13,14,.79)+L('M9 31L33 10',8)+put(shard,22,23,.7));
glyph('camera_depth',put(chunk,8,10,.56)+put(chunk,23,22,.65)+pair(A('M20 1H31V12H28V4H20Z')));
glyph('motion_blur',speed+block(14,11,13,14,5));
glyph('extra_effects',shine(10,17,2)+shine(23,7,1.35)+shine(25,25,.93));
glyph('dynamic_audio',speaker);
glyph('codex',book);
glyph('kind_ranged',A('M5 28L14 16L24 7V2L32 0L30 9H25L17 17L8 29L9 32H1V24Z')+L('M7 5H19L27 13V25M7 6L26 25',2,W));
glyph('kind_goal',paw);
glyph('kind_boss',crown);
glyph('kind_animation',bracket+A('M11 7L24 16L11 25Z'));
glyph('kind_melee',A('M2 24L5 21L8 24L21 11L23 5L31 1L28 11L11 27L14 30L10 33L7 29L4 32L1 29L4 26Z')+A('M2 17L6 13L20 27L16 31Z'));

// Rasterize with a hard alpha threshold and explicit transparent gutters.
// There is no fragment shader or per-frame model draw in the client.
async function raster(name, units) {
 const svg=art[name];
 if(!svg)throw Error('Missing silhouette '+name);
 const size=512;
 const doc='<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="-16 -16 64 64" stroke-linecap="butt" stroke-linejoin="miter"><rect x="-16" y="-16" width="64" height="64" fill="#000"/>'+svg+'</svg>';
 const buf=await sharp(Buffer.from(doc)).removeAlpha().greyscale().raw().toBuffer();
 let x0=size,y0=size,x1=-1,y1=-1;
 for(let i=0;i<buf.length;i++)if(buf[i]>116){
  const x=i%size,y=Math.floor(i/size);
  x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
 }
 if(x0<2||y0<2||x1>=size-2||y1>=size-2||x1<x0)throw Error('Out of bounds: '+name);
 const edge=units===64?3:2, span=units-edge*2;
 let s=span/Math.max(x1+1-x0,y1+1-y0),w=Math.round((x1+1-x0)*s),h=Math.round((y1+1-y0)*s);
 const sm=await sharp(buf,{raw:{width:size,height:size,channels:1}}).extract({left:x0,top:y0,width:x1-x0+1,height:y1-y0+1}).resize(w,h,{fit:'fill'}).greyscale().raw().toBuffer();
 const alpha=Buffer.alloc(units*units);let n=0;
 for(let y=0;y<h;y++)for(let x=0;x<w;x++)if(sm[y*w+x]>=126){
  alpha[(Math.floor((units-h)/2)+y)*units+Math.floor((units-w)/2)+x]=255;n++;
 }
 return {name,mask:alpha,area:n/(units*units)};
}
async function sheet(keys,columns,units,dest) {
 const width=columns*units,height=units*Math.ceil(keys.length/columns);
 const pix=Buffer.alloc(width*height*4), seen=new Set(), stats=[];
 for (const [i,k] of keys.entries()){
  const t=await raster(k,units);
  let mark=t.mask.toString('base64');if(seen.has(mark))throw Error('Identical shape at '+k);seen.add(mark);
  if(t.area<=1/14 || t.area>=.90)throw Error('Unbalanced silhouette '+k+' ('+t.area+')');
  stats.push([k,+t.area.toFixed(4)]);
  const off=(i%columns)*units+width*Math.floor(i/columns)*units;
  for (let n=0;n<t.mask.length;n++)if(t.mask[n])pix.writeUInt32BE(0xffffffff,4*(off+n%units+width*Math.floor(n/units)));
 }
 await sharp(pix,{raw:{width,height,channels:4}}).png({palette:true,colours:2,dither:0,effort:10,compressionLevel:9}).toFile(dest);
 return stats;
}
module.exports={art,sheet};
