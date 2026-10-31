"""Bounded, read-only Java NBT decoding for local structure import tools."""
from pathlib import Path
import struct,io,zlib,gzip,uuid,json,collections

def read_nbt(data):
    source=io.BytesIO(data)
    def take(n):
        value=source.read(n); assert len(value)==n; return value
    def num(code): return struct.unpack('>'+code,take(struct.calcsize(code)))[0]
    def string(): return take(num('H')).decode('utf-8',errors='replace')
    def count():
        n=num('i'); assert 0<=n<=1000000; return n
    def tag(kind):
        if kind in {1,2,3,4,5,6}: return num({1:'b',2:'h',3:'i',4:'q',5:'f',6:'d'}[kind])
        if kind==7: return list(take(count()))
        if kind==8: return string()
        if kind==9:
            child=num('B'); return [tag(child) for _ in range(count())]
        if kind==10:
            values={}
            while True:
                child=num('B')
                if child==0: return values
                name=string(); values[name]=tag(child)
        if kind in {11,12}: return [num('i' if kind==11 else 'q') for _ in range(count())]
        raise ValueError(kind)
    kind=num('B'); assert kind==10; string(); return tag(kind)

