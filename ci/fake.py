import http.server, json, struct, zlib, io, wave, math, urllib.parse
def png(c):
    w=h=256
    raw=b''.join(b'\x00'+bytes(v for x in range(w) for v in (c if (x//64+y//64)%2 else (40,40,40))) for y in range(h))
    ch=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    return b'\x89PNG\r\n\x1a\n'+ch(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+ch(b'IDAT',zlib.compress(raw))+ch(b'IEND',b'')
def wav():
    b=io.BytesIO(); f=wave.open(b,'wb'); f.setnchannels(1); f.setsampwidth(2); f.setframerate(8000)
    f.writeframes(b''.join(struct.pack('<h',int(2000*math.sin(i/3))) for i in range(8000*150))); f.close(); return b.getvalue()
AUDIO=wav()
SONGS=[("a","Дико, например","(E) Pharaoh"),("b","Последний звонок","МС Хованский"),("c","Очень длинное название песни, которое не помещается в одну строку на экране телевизора","Ганвест")]
LINES=["Э-йоу, это последний звонок","Мы выходим из школы и больше не вернёмся назад никогда","Звенит звонок","А на улице весна","Вторая строка после припева"]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(s):
        p=urllib.parse.urlparse(s.path).path.strip('/').split('/')
        if p[0]=='library': body,t=json.dumps([{"key":k,"title":n,"artist":a,"durationMs":150000} for k,n,a in SONGS]).encode(),'application/json'
        elif p[0]=='lyrics':
            body,t=json.dumps({"kind":"synced","lines":[{"t":i*6000,"x":LINES[i%5]} for i in range(25)]}).encode(),'application/json'
        elif p[0]=='cover': body,t=png({"a":(200,60,120),"b":(60,120,200),"c":(60,180,90)}[p[1]]),'image/png'
        else: body,t=AUDIO,'audio/wav'
        s.send_response(200); s.send_header('Content-Type',t); s.send_header('Content-Length',str(len(body))); s.end_headers()
        try: s.wfile.write(body)
        except Exception: pass
http.server.ThreadingHTTPServer(('0.0.0.0',8766),H).serve_forever()
