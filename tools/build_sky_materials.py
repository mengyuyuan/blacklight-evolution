"""Build original pixel materials for the Blacklight introduction and five skies.
Run with Python, NumPy, SciPy and Pillow. No source art is required.
"""
from pathlib import Path
import numpy as np
from scipy.ndimage import map_coordinates
from PIL import Image

OUT = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/blacklight/textures/sky'
OUT.mkdir(exist_ok=True, parents=True)
rng = np.random.default_rng(1118)
lattice = rng.standard_normal((71, 71, 71)).astype('f')


def sat(a):
    return np.clip(a, 0., 1.)


def ramp(a, low, high):
    x = sat((a-low)/(high-low))
    return x*x*(3-2*x)


def field(x, y, z, scale, key=0):
    p = np.array(np.broadcast_arrays(x, y, z)) * scale + key*17.27
    # Cubic easing keeps the direction field smooth at lattice boundaries.
    f = p - np.floor(p)
    p += f*f*(3-2*f) - f
    return map_coordinates(lattice, p, order=1, mode='grid-wrap')


def fbm(x, y, z, scale, key=0, layers=5, persistence=.56):
    return sum(field(x,y,z,scale*2.07**i,key+i)*persistence**i for i in range(layers))


def rgb(hexcode):
    return np.array(list(bytes.fromhex(hexcode)))


def grade(a, *colors):
    t = np.linspace(0., 1., len(colors))
    return np.stack([np.interp(a, t, c) for c in np.array([rgb(s) for s in colors]).T], -1)


def rgba(color, opacity=1):
    return np.concatenate([color, np.broadcast_to(255*sat(opacity), color.shape[:-1])[..., None]], -1)


def blend(a, b, t):
    t = np.asarray(t)[..., None]
    return (1-t)*a+t*b


def save(name, pixels):
    Image.fromarray(np.clip(np.rint(pixels),0,255).astype('uint8')).save(OUT/(name+'.png'), optimize=True)


def introduction():
    # 8 x 8 tiles. Only 16 small frames loop. The body silhouettes and shadow are real meshes.
    n = 128
    atlas = np.zeros((1024,1024,4), dtype=np.float32)
    def tile(i, tex):
        x, y = (i%8)*n, (i//8)*n
        atlas[y:y+n,x:x+n] = tex

    v, u = (np.indices((n,n))+.5)*2/n-1
    q = fbm(u,v,0,2.1,4)
    r = fbm(u,v,0,2.3,11)
    a = fbm(u,v,0,1.8,40)
    b = fbm(u,v,0,2,59)
    x0, y0 = u+.073*q, v+.072*r
    for i in range(16):
        angle = i*np.pi/8
        dx, dy = .024*np.cos(angle), .024*np.sin(angle)
        x, y = x0+dx*a+dy*b, y0+dy*a-dx*b
        flow = fbm(x,y,.06*np.cos(angle),4.0,3,5,.7)
        granules = field(x,y,.025*np.sin(angle),35,3)
        light = .55+.136*flow+.081*granules+.049*q
        tile(i, rgba(grade(np.round(light*25)/25,'cc380e','f4580d','ff8421','ff9f32','ffbf51','ffdb87','fff4b9','fffde5')))

    # Sample all three visible faces in a common volume. Coastlines and clouds continue over edges.
    for side,(x,y,z) in enumerate(((u,-v,1),(1,-v,-u),(u,1,v))):
        h = fbm(x,y,z,3.1,42)
        detail = fbm(x,y,z,14,6,4)
        albedo = .54+.094*h+.061*detail+.05*field(x,y,z,59,33)
        for _ in range(19):
            cx,cy = rng.uniform(-.87,.87,2)
            radius = rng.uniform(.028,.14)
            if cx < -.77: continue
            d = np.sqrt((u-cx)**2+(v-cy)**2)/radius+.052*detail
            pit = ramp(d,1,.89)
            sun = (.56*(u-cx)+.82*(v-cy))/radius
            albedo -= pit*(.27-.20*sun)
            albedo += np.exp(-((d-1)/.125)**2)*(.1-.18*sun)
        tile(16+side,rgba(grade(np.round(albedo*30)/30,'28364c','536179','99acc8','cddbed','f5fafc')))
        lat = np.abs(y)
        land = .79*h+.31*fbm(x,y,z,1.23,7)+.23*detail-.04
        sea = grade(.53+land*.50+.047*detail,'0b2451','0d3774','135ca9','1f99c3','7ce3e5')
        biome = fbm(x,y,z,2,24)
        greens = grade(.48+land*.38+.136*detail+.077*biome,'124851','19634b','38804c','589145','8eaf59','bac482')
        greens = blend(greens,grade(.46+.21*detail,'8f6142','d6a75e','fce292'),ramp(biome-lat*2, .79,1.48))
        ground = np.where((land > 0)[...,None], greens, sea)
        ground = blend(ground,rgb('b4dbee'),ramp(lat+.09*detail,.9,1.22)*.82)
        tile(19+side,rgba(np.round(ground/5)*5))
        cloud = fbm(x+.20*np.sin(y*7+z*1.1),y*2.74,z,3.1,81,5,.65)
        white = grade(.5+.19*cloud,'82a3c1','bbd8e7','f7ffff')
        tile(22+side,rgba(white,np.round(ramp(cloud,.07,1.05)*5)/5))

    # Sunspots are separate pigment, so the bright convection can drift underneath them.
    stain = np.zeros_like(u)
    for cx,cy,w,h in ((-.44,.48,.097,.101),(-.34,.37,.073,.08),(-.55,.42,.033,.04),
                      (.51,-.16,.129,.108),(.69,-.23,.079,.093),(.43,-.28,.041,.031),(.62,-.035,.033,.024)):
        dist = np.hypot((u-cx)/w,(v-cy)/h)+.115*field(u,v,0,35,10)
        stain = np.maximum(stain, ramp(dist,1.76,.38))
    tile(25,rgba(grade(stain,'ac451a','8c3b12','4e2419','200f18'),stain*.94))
    rho = np.hypot(u,v)
    white = np.ones_like(u)[...,None]*[255,255,255]
    tile(26,rgba(white,np.exp(-4.75*rho**1.55)*sat((1-rho)*8)))
    tile(27,rgba(white))
    tile(28,rgba(white,sat(np.exp(-7*rho)+.45*np.exp(-3*rho-48*np.minimum(abs(u),abs(v))))))
    ore = fbm(u,v,0,4.1,1,4)
    tile(29,rgba(grade(np.round((.45+.17*ore)*9)/9,'03040b','11101e','231726','492031','7f2433')))
    tile(30,rgba(white,sat(.9-1.2*rho)*np.exp(-18*v*v)))
    tile(31,rgba(white,sat((1-rho)*4)*np.exp(-2.8*rho*rho)))

    sy,sx = np.indices((256,1024))
    sx,sy = sx/255,sy/255
    sw = fbm(sx,sy,2,2.5,3,6)
    dust = fbm(sx,sy,1,7.1,14,5)+.46*sw
    stripe = np.exp(-12*(sy+.29*sx-1.05+.062*sw)**2)
    space = grade(.19+stripe*(.38+.076*dust)+.041*sw,'030311','080919','0e1126','1d2135','422337')
    atlas[512:768] = rgba(space)
    cy,cx = np.indices((256,512))
    cx,cy = cx/255,cy/255
    mist = fbm(cx+.16*np.cos(8*cy),cy*1.6,0,3,17,6,.64)
    wisps = grade(.58+.14*mist,'354663','607995','9eb7d0','bed0df','e1eee9')
    atlas[768:,:512] = rgba(wisps)
    save('orbit',atlas)


def canopy():
    from scipy.spatial import cKDTree
    # Stereographic view from below. The circle r=1 is the horizon, r=0 is overhead.
    n = 768
    y,x = (np.indices((n,n))+.5)*2/n-1
    r = np.hypot(x,y)
    angle = np.arctan2(y,x)
    w = fbm(x,y,0,2.45,2,5)
    v = fbm(x,y,1,2.15,25,5)
    a = x+.069*w
    b = y+.072*v
    folds = fbm(a,b,0,5,49,5)
    detail = fbm(a,b,4,12,11,4)
    # The warped distance field gives every opening a thick rim and nested fine veins.
    points = rng.uniform(-1.38,1.38,(207,2))
    distances,_ = cKDTree(points).query(np.stack([a,b],axis=-1),k=2)
    gutter = distances[...,1] - distances[...,0]
    spine = np.exp(-np.square(gutter/.0074))
    wall = np.exp(-np.square(gutter/.022))
    welt = np.exp(-np.square((gutter-.012)/.0056))
    opening = gutter*7.3 + .137*folds + .052*detail
    edge = .70+.052*np.sin(9*angle+.7)+.041*np.cos(17*angle+1.3)+.047*w-.024*folds
    lip = ramp(edge-r,.0,.034)
    pigment = .48+.128*folds+.027*detail+.15*r-.34*wall+.07*welt
    grain = np.round(pigment*19)/19
    color = grade(grain,'0c0915','1b1124','301a31','512338','832e40','ae4c46')
    seam = ramp(edge-r,.052,.00)*ramp(edge-r,-.002,.022)
    color = blend(color,rgb('ce4b41'),seam*.59 + welt*.14)
    color = blend(color,rgb('100b19'),spine*.69)
    alpha = lip*(.67+.25*wall+.057*detail)*ramp(opening,1.04,.72)
    alpha = np.round(sat(alpha)*24)/24
    save('membrane',rgba(np.where((alpha>0)[...,None],color,0),alpha))

    # Fine, broken filaments connect distant clouds before the membrane is visible.
    fine = fbm(a,b,2,2.4,68,4,.49)
    capillary = np.exp(-np.square((fine+.18*detail)/.057))
    tracer = np.exp(-np.square(gutter/.0026))
    opacity = ramp(.96-r,.0,.125)*ramp(-w,-1.25,.1)
    threads = np.round(sat(opacity*(.29*capillary+.74*tracer+.06*wall))*11)/11
    save('filaments',rgba(np.broadcast_to(rgb('1d0d21'),color.shape),threads))

    # A separate dense layer closes the holes in stage V, leaving the last band of sky exposed.
    hem = .888+.031*np.sin(angle*17+1.9)+.039*np.sin(angle*9-1.7)+.026*folds
    border = ramp(hem-r,0,.028)
    occlusion = .29+.086*folds+.056*detail+.12*r+.11*welt-.23*wall
    shade = grade(np.round(occlusion*20)/20,'080913','100d1c','231126','38192b','582138','893439')
    shine = ramp(hem-r,.030,.00)*ramp(hem-r,.001,.014)
    shade = blend(shade,rgb('ce4540'),shine*.55+.061*welt+.078*spine)
    save('vault',rgba(np.where((border>0)[...,None],shade,0),np.round(border*30)/30))


def fibres():
    # A ridge with a dark edge, fine strands and a taper lit from below. V can repeat.
    y,x = np.indices((128,128)) / 128.
    bend = x+.018*np.sin(21*x+2*np.pi*y)+.023*np.cos(4*np.pi*y-.5)
    channels = .24*np.cos(22*bend-1.4)+.08*np.cos(43*bend-.8)
    grooves = np.round((.31+channels+.11*np.sin(18*x+2*np.pi*y))*18)/18
    layer = grade(grooves,'070612','0d0b19','221324','391b29','663044')
    core = np.exp(-np.square((bend-.37)/.025))+.52*np.exp(-np.square((bend-.79)/.015))
    layer = blend(layer,rgb('ad2535'),core*.7)
    layer = blend(layer,rgb('070611'),ramp(abs(x-.5),.37,.5)*.76)
    save('suspensor',rgba(layer))
    # Unattenuated white swatch, warm glint, and a pixel-stepped bite for the sun and moon.
    y,x = (np.indices((128,128))+.5)*2/128-1
    glow = np.exp(-5.8*np.hypot(x,y)**1.65)
    tex = np.zeros((256,256,4))
    tex[:128,:128] = 255
    tex[:128,128:] = rgba(np.ones_like(x)[...,None]*rgb('ffb484'),glow)
    tx,ty = np.floor((x+1)*10),np.floor((y+1)*10)
    z = ((tx-9.3)-2.6*np.maximum(0,(ty-7)/6))**2*.62+(ty-7.2)**2
    depth = 43 + np.floor(5*np.cos(2*tx+ty))
    cut = (ty>=5) & (z<depth)
    bite = grade((z+6*ty)/125,'060510','0c0915','301222','781b2d','f2653a')
    tex[128:,:128] = rgba(bite,cut)
    save('umbra',tex)


if __name__=='__main__':
    introduction()
    canopy()
    fibres()
