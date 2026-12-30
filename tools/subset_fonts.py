from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools import subset
import glob,os
def go(src,dst,lim,uni):
    f=TTFont(src)
    o=subset.Options(); o.layout_features=['*']; o.name_IDs=['*']; o.notdef_outline=True
    s=subset.Subsetter(o); s.populate(unicodes=uni); s.subset(f); f.save('t.ttf')
    f=instancer.instantiateVariableFont(TTFont('t.ttf'),lim); f.save(dst); os.remove('t.ttf')
    print(dst,os.path.getsize(dst),sorted({x.FeatureTag for x in f['GSUB'].table.FeatureList.FeatureRecord}))
U=list(range(0x20,0x180))+list(range(0x2000,0x2070))+[0x20B9,0x20AC,0x2122,0x2190,0x2191,0x2192,0x2193,0x2212,0x2248,0x2260,0x2264,0x2265,0x00B5,0x03BC,0x2070,0x2074,0x2079]+list(range(0x2080,0x208a))
go(glob.glob('AnekLatin*')[0],'anek_latin.ttf',{'wght':(400,700),'wdth':(100,125)},U)
