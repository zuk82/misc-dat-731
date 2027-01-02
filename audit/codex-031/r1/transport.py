"""Separate synthetic transport challenge for existing mixed WEB, no new grammar."""
from pathlib import Path
import json,sys
here=Path(__file__).parent
d=Path(sys.argv[1])
s=(here/'Probe.kt').read_text().replace('class Probe31','class Transport31')
s=s.replace('override var groqApiKey=""','override var groqApiKey="mock-groq"')
s=s.replace('field(web,"searchWeb").set(web,lookup)','''com.example.asu.web.WebSearchClient.fetcher={url->
            event("http",url)
            if(mode=="endpoint") prefs.remoteReasoning=false
            if(mode=="primary") """<a class="result__a" href="https://example.org/r-batu">Batu</a>"""
            else """<html></html>"""
        }''')
s=s.replace('val provider=object:LlmProvider','fun provider(name:String)=object:LlmProvider')
s=s.replace('event("model","gemini",prompt,systemInstruction.orEmpty())','''event("model",name,prompt,systemInstruction.orEmpty())
                if(mode=="limit") throw LlmException("rate limit 429")
                if(mode=="fallback" && name=="gemini") throw LlmException("provider down")
                if(mode=="revoke") { prefs.remoteReasoning=false; throw LlmException("offline") }
                if(mode=="foreign") return """{"type":"action","action":"webSearch","target":"asing","details":""}"""''')
s=s.replace('emit(generateResponse(prompt,systemInstruction))','''if(mode=="broken") {
                    event("model",name,prompt,systemInstruction.orEmpty())
                    emit("{")
                    throw LlmException("interrupted")
                }
                emit(generateResponse(prompt,systemInstruction))''')
s=s.replace('AiBrain(prefs,{provider},{provider},{_,_->provider},{provider})',
            'AiBrain(prefs,{provider("gemini")},{provider("groq")},{_,_->provider("groq-alt")},{provider("gemini-alt")})')
s=s.replace('StrictMode.setThreadPolicy(old)','com.example.asu.web.WebSearchClient.fetcher={error("synthetic only")}; StrictMode.setThreadPolicy(old)')
(d/'Transport.kt').write_text(s)
with (d/'transport.cases').open('w') as f:
    for mode in ['primary','backup','endpoint','limit','fallback','revoke','broken','off','foreign']:
        print(json.dumps(dict(id='net-'+mode,input='Catat “Rahasia993” dan hitung 91 tambah 2 dan cari di web batu',
                              mode=mode,lane='main',answer='')),file=f)
