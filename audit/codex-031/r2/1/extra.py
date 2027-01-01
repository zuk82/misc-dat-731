"""Extend the CP47 synthetic driver. All model and web destinations are local doubles."""
import csv,json,sys
from pathlib import Path
a=Path(__file__).parent
p=Path(sys.argv[1])
s=p.read_text().replace('override var groqApiKey=""','override var groqApiKey="fixture-q"')
s=s.replace('    fun note(k:String)', '    @JvmStatic fun note(k:String)')
s=s.replace('                if(mode=="down")','''                if(mode=="chat" && "Pixel" in prompt) return "Pixel adalah nama lini ponsel."
                if(mode=="chat") return "Pelangi terjadi saat cahaya dibiaskan."
                if(mode=="fallback") throw LlmException("offline")
                if(mode=="rights") {
                    event("withdraw")
                    prefs.remoteReasoning=false
                }
                if(mode=="down")''')
s=s.replace('val brain=AiBrain(prefs,{provider},{provider},{_,_->provider},{provider})','''val backup=object:LlmProvider {
            override suspend fun generateResponse(prompt:String,systemInstruction:String?):String {
                event("model","groq",prompt,systemInstruction.orEmpty())
                check(mode=="fallback")
                return "Embun terjadi karena pengembunan uap air."
            }
            override fun streamResponse(prompt:String,systemInstruction:String?)=flow { emit(generateResponse(prompt,systemInstruction)) }
        }
        val brain=AiBrain(prefs,{provider},{backup},{_,_->error("third")},{error("fourth")})''')
s=s.replace('            val history=db.chatDao()', '''            if(id=="recover") {
                val owner=requireNotNull(prefs.currentChatHistoryScope())
                fun permit()=prefs.isCurrentChatHistoryScope(owner)
                check(permit())
                val before=db.chatDao().getRecentMessagesForScope(owner.profileId,owner.sessionId,30)
                check(permit())
                event("readback",before.count { it.role=="ai" && "Pelangi" in it.content })
                check(prefs.rotateChatHistorySession())
                val after=requireNotNull(prefs.currentChatHistoryScope())
                val fresh=db.chatDao().getRecentMessagesForScope(after.profileId,after.sessionId,30)
                event("rotated",fresh.count { "Pelangi" in it.content })
            }
            val history=db.chatDao()''')
p.write_text(s)
def add(k,x,mode='ok',answer=''):
 print(json.dumps(dict(id=k,lane='main',input=x,mode=mode,answer=answer)))
if __import__('os').getenv('R21_MATCH')=='1':
 for i in range(31):
  for group,request in [('calc','hitung 832741 kurang 16'),('mix','hitung 832741 kurang 16 dan cari di web bunga kapas')]:
   add('paired-%s-%02d'%(group,i),request)
 sys.exit(0)
add('history','Simpan lokal Sawo314','chat','Ceritakan tentang pelangi')
add('rights','Cari berita anggrek','rights')
add('fallback','Jelaskan embun','fallback')
add('recover','Ceritakan tentang pelangi','chat')
add('chat-ok','Ceritakan tentang pelangi','chat')
for k,x,*_ in list(csv.reader((a/'oracle.tsv').open(),delimiter='\t'))[1:]:
 if k in ['N1','N2','N3','N4','N5','N6','N11']:add(k,x,'empty' if k=='N2' else 'chat' if k=='N6' else 'ok')
add('web-failed','cari di web kaktus serta hitung 53 kurang 8','empty')
add('written','hitung dua puluh tambah lima dan cari di web kaktus 2024')
add('v1','hitung 42 kurang 5 dan cari di web panduan v1')
add('v1-guard','hitung 43 kurang 6 dan cari di web migrasi kupu-kupu')
add('P1b-control','cari di web motif awan pesisir lalu hitung 37 tambah 8','empty')
add('amount','hitung 42 kurang 5 rupiah dan cari di web panduan')
add('price','cari di web kaktus lalu hitung dua kali harga itu','empty')
add('hold','hitung 42 kurang 5 dan cari di web sandi 83951')
for i in range(31):
 for group,request in [('calc','hitung 51 kurang 6'),('mix','hitung 51 kurang 6 serta cari di web kaktus 2025'),('preview','Simulasikan cari di web bunga kapas')]:
  add('perf-%s-%02d'%(group,i),request)
