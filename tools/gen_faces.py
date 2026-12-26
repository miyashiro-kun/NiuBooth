# Membuat stiker wajah bertekstur. Satuan: jarak antar mata = 100, (0,0) = tengah mata.
import numpy as np, cv2, os
S,W,H=3,500,520; OX,OY=250,340; OUT='app/src/main/assets/face'
rng=np.random.default_rng(7)
def px(p): return np.int32([((x+OX)*S,(y+OY)*S) for x,y in p])
def blank(): return np.zeros((H*S,W*S,4),np.float32)
def m(): return np.zeros((H*S,W*S),np.uint8)
def poly(p):
    k=m(); t=np.array(p+p[:1],float); c=[]
    for i in range(len(p)):   # Catmull-Rom: tepi melengkung
        a,b,d,e=t[i-1],t[i],t[i+1],t[(i+2)%len(p)]
        for u in np.linspace(0,1,12): c.append(.5*(2*b+(d-a)*u+(2*a-5*b+4*d-e)*u*u+(3*b-a-3*d+e)*u**3))
    cv2.fillPoly(k,[px(c)],255,cv2.LINE_AA); return k
def oval(x,y,rx,ry):
    k=m(); cv2.ellipse(k,(int((x+OX)*S),int((y+OY)*S)),(int(rx*S),int(ry*S)),0,0,360,255,-1,cv2.LINE_AA); return k
def line(p,w):
    k=m(); cv2.polylines(k,[px(p)],False,255,int(w*S),cv2.LINE_AA); return k
def over(d,rgb,a):
    a=a[...,None]; oa=a+d[...,3:]*(1-a)
    d[...,:3]=(rgb*a+d[...,:3]*d[...,3:]*(1-a))/np.maximum(oa,1e-6); d[...,3:]=oa
def solid(d,k,col,bevel=12,gloss=.3,grain=.03,alpha=1.,shine=30):
    a=k.astype(np.float32)/255
    h=np.minimum(cv2.distanceTransform((k>127).astype(np.uint8),cv2.DIST_L2,5),bevel*S)/(bevel*S)
    h=cv2.GaussianBlur(np.sqrt(h*(2-h)),(0,0),2*S)*bevel*S
    gy,gx=np.gradient(h); n=np.dstack([-gx,-gy,np.ones_like(h)]); n/=np.linalg.norm(n,axis=2,keepdims=True)
    l=np.array([-.45,-.65,.62]); l/=np.linalg.norm(l); hv=l+[0,0,1]; hv/=np.linalg.norm(hv)
    noise=cv2.GaussianBlur(rng.standard_normal(h.shape).astype(np.float32),(0,0),1)*grain*2
    rgb=np.array(col,np.float32)/255*(.38+.75*np.clip(n@l,0,1)+noise)[...,None]+(np.clip(n@hv,0,1)**shine*gloss)[...,None]
    over(d,np.clip(rgb,0,1),a*alpha)
def fur(d,k,col,flow,n=5000,length=11):
    ys,xs=np.nonzero(k>100); y0,y1=ys.min(),ys.max()
    layer=np.zeros((H*S,W*S,3),np.uint8); a=m()
    for i in rng.choice(len(xs),n):
        x,y=xs[i],ys[i]; t=flow(x/S-OX,y/S-OY)+rng.normal(0,.22); L=length*S*rng.uniform(.5,1.3)
        e=(int(x+np.cos(t)*L),int(y+np.sin(t)*L))
        v=rng.uniform(.65,1.3)*(1.15-.35*(y-y0)/max(1,y1-y0))
        cv2.line(layer,(int(x),int(y)),e,[min(255,c*v) for c in col],S//2+1,cv2.LINE_AA)
        cv2.line(a,(int(x),int(y)),e,235,S//2+1,cv2.LINE_AA)
    over(d,layer/255.,a/255.)
def save(name,d):
    sh=cv2.GaussianBlur(np.roll(d[...,3],(7*S,3*S),(0,1)),(0,0),6*S)*.38
    out=blank(); over(out,np.array([.08,.04,.03]),sh); over(out,d[...,:3],d[...,3])
    out=cv2.resize(out,(W*2,H*2),interpolation=cv2.INTER_AREA)
    cv2.imwrite(f'{OUT}/{name}.png',(np.clip(out[...,[2,1,0,3]],0,1)*255).astype(np.uint8))
def mir(p,s): return [(x*s,y) for x,y in p]
up=lambda x,y:-np.pi/2+x*.006
def ears(d,outer,inner,col,pink,n,length):
    for s in (-1,1):
        o,i=poly(mir(outer,s)),poly(mir(inner,s))
        solid(d,o,col,20,.05,.12); fur(d,o,col,up,n,length)
        solid(d,i,pink,14,.08,.08,.92); fur(d,i,(245,225,215),up,350,length*1.2)

h=blank(); ears(h,[(38,-112),(78,-175),(138,-215),(140,-150),(118,-95)],[(62,-122),(92,-168),(126,-192),(122,-145),(108,-116)],(48,40,44),(214,128,140),3500,9)
for s in(-1,1):
    for dy in(-12,2,16): solid(h,line([(s*42,70+dy*.4),(s*90,66+dy),(s*140,70+dy*1.8)],1.1),(240,236,230),1)
save('neko_head',h)
h=blank(); ears(h,[(22,-108),(30,-210),(52,-305),(85,-315),(94,-250),(82,-160),(68,-108)],[(40,-128),(45,-215),(61,-283),(77,-290),(78,-235),(62,-130)],(232,226,220),(232,150,160),4200,8); save('kelinci_head',h)
h=blank()
for s in(-1,1):
    o=poly(mir([(55,-110),(105,-150),(165,-135),(188,-65),(170,15),(140,5),(115,-65)],s))
    solid(h,o,(126,78,42),24,.05,.12); fur(h,o,(140,88,48),lambda x,y,s=s:np.pi/2-s*.3,5500,13)
save('anjing_head',h)
n=blank(); solid(n,poly([(-27,52),(0,46),(27,52),(17,72),(0,79),(-17,72)]),(30,24,26),14,.7,.14,shine=45)
for s in(-1,1): solid(n,oval(s*11,66,6,4),(6,4,4),3,0)
solid(n,poly([(-17,118),(0,114),(17,118),(19,152),(0,168),(-19,152)]),(226,92,118),15,.3,.12); solid(n,line([(0,118),(0,155)],2),(160,45,72),2)
save('anjing_nose',n)
h=blank()
for s in(-1,1):
    for p,w in(([(32,-108),(62,-165),(75,-225),(66,-285)],13),([(68,-180),(108,-205),(132,-250)],9),([(74,-225),(100,-260),(102,-290)],7)):
        solid(h,line(mir(p,s),w),(150,104,62),w/2,.18,.2)
save('rusa_head',h)
def ball(rx,ry,col):
    n=blank(); solid(n,oval(0,60,rx,ry),col,rx,.85,.04,shine=40); return n
save('rusa_nose',ball(21,18,(205,28,32)))
save('badut_nose',ball(28,27,(225,20,30)))
h=blank()
for s in(-1,1):
    for x,y,r in((100,-95,42),(125,-55,36),(70,-135,40)): o=oval(s*x,y,r,r); fur(h,o,(232,92,20),lambda a,b:rng.uniform(0,6.28),2600,10)
save('badut_head',h)
g=blank()
for s in(-1,1):
    lens=poly(mir([(12,-22),(50,-29),(91,-22),(88,14),(55,30),(20,19)],s))
    solid(g,lens,(28,34,42),6,.2,.01,.62)
    over(g,np.ones(3),(cv2.GaussianBlur(line(mir([(28,-18),(48,-19)],s),7),(0,0),4*S)&lens)/255*.55)
    rim=cv2.dilate(lens,np.ones((5*S,5*S)))-cv2.erode(lens,np.ones((3*S,3*S)))
    solid(g,rim,(34,28,26),3,.6); solid(g,line(mir([(92,-18),(125,-20),(140,-6)],s),5),(34,28,26),2.5,.5)
solid(g,line([(-13,-16),(0,-22),(13,-16)],4),(34,28,26),2,.6)
save('kacamata_head',g)
def gems(d,pts):
    for x,y,r,c in pts: solid(d,oval(x,y,r+2.5,r+2.5),(226,178,64),3,.7); solid(d,oval(x,y,r,r),c,r,1.,.1,shine=18)
h=blank()
solid(h,poly([(-88,-108),(-106,-196),(-76,-170),(-52,-158),(-28,-190),(0,-236),(28,-190),(52,-158),(76,-170),(106,-196),(88,-108),(0,-128)]),(232,182,60),11,.85,.07,shine=14)
solid(h,line([(-86,-119),(0,-139),(86,-119)],13),(214,160,45),6,.8,.05)
gems(h,[(0,-164,11,(190,15,50)),(-48,-132,7,(20,80,190)),(48,-132,7,(20,80,190)),(0,-228,6,(235,235,245)),(-103,-192,5,(235,235,245)),(103,-192,5,(235,235,245))])
save('mahkota_head',h)
h=blank()
solid(h,poly([(-72,-132),(-78,-262),(0,-275),(78,-262),(72,-132),(0,-122)]),(38,36,42),34,.18,.14)
solid(h,poly([(-75,-165),(0,-154),(75,-165),(73,-136),(0,-124),(-73,-136)]),(140,24,34),8,.3,.1)
solid(h,oval(0,-126,124,17),(34,32,38),12,.25,.14); save('gentleman_head',h)
n=blank()
for s in(-1,1):
    o=poly(mir([(0,82),(22,80),(48,92),(68,83),(55,103),(28,104),(0,95)],s))
    fur(n,o,(62,40,26),lambda x,y,s=s:(.35 if s>0 else np.pi-.35),2200,8)
save('gentleman_nose',n)
h=blank()
for s in(-1,1): solid(h,poly(mir([(36,-104),(52,-165),(96,-206),(80,-160),(76,-108),(55,-96)],s)),(150,14,22),16,.55,.2)
save('iblis_head',h)
h=blank(); ring=oval(0,-205,88,24)-oval(0,-205,70,14)
over(h,np.array([1,.86,.4]),cv2.GaussianBlur(ring,(0,0),10*S)/255*.9); solid(h,ring,(255,224,120),5,1.,.02); save('malaikat_head',h)
