# Konversi model Jeeliz (Apache-2.0) ke .bin: x,y,z,nx,ny,nz,u,v. Satuan: jarak mata = 100.
import json, sys, shutil, numpy as np
R=sys.argv[1]; D=R+'/demos/threejs/'; O='app/src/main/assets/3d/'
import os; os.makedirs(O,exist_ok=True)
def conv(name,src,scale,off):
    g=json.load(open(D+src))['data']; at=g['attributes']; i=np.array(g['index']['array'])
    get=lambda k,n: np.array(at[k]['array'],np.float32).reshape(-1,n)[i]
    p=get('position',3)*np.float32(scale)+np.float32(off)
    if 'normal' in at: n=get('normal',3)/np.float32(np.broadcast_to(scale,3))
    else:
        t=p.reshape(-1,3,3); n=np.repeat(np.cross(t[:,1]-t[:,0],t[:,2]-t[:,0]),3,0)
    n=n/np.maximum(np.linalg.norm(n,axis=1,keepdims=True),1e-9)
    uv=get('uv',2) if 'uv' in at else np.zeros((len(p),2))
    np.hstack([p,n,uv]).astype('<f4').tofile(O+name+'.bin')
j=135; base=np.array([0,-68,0])
conv('dog_ears','dog_face/models/dog/dog_ears.json',.025*j,base+[0,-.3*j,0])
conv('dog_nose','dog_face/models/dog/dog_nose.json',.018*j,base+[0,-.05*j,.15*j])
for n,f in (('frames','glassesFrames'),('lenses','glassesLenses')): conv(n,f'glassesVTO/models3D/{f}.json',1.1,[0,-37,0])
for n,f in (('helmet','helmet'),('visor','visiere')): conv(n,f'rupy_helmet/models/helmet/{f}.json',.037*j,base+[0,-.3*j,-.5*j])
conv('tiger','tiger/TigerHead.json',np.array([2,3,2])*j,base+[0,.2*j,-.48*j])
for a,b in (('dog_face/models/dog/texture_ears.jpg','dog_ears.jpg'),('dog_face/models/dog/alpha_ears_1024.jpg','dog_ears_a.jpg'),
    ('dog_face/models/dog/texture_nose.jpg','dog_nose.jpg'),('rupy_helmet/models/helmet/diffuse_helmet.jpg','helmet.jpg'),('tiger/headTexture2.png','tiger.png')):
    shutil.copy(D+a,O+b)
shutil.copy(R+'/LICENSE',O+'LICENSE-jeeliz.txt')
