import sys,json,pathlib,csv
p=pathlib.Path(sys.argv[1])
s=p.read_text().replace('override var groqApiKey=""','override var groqApiKey="mock-g20"')
s=s[:s.index('        val provider=object:')]+'''        val transport:(java.net.URL)->java.net.HttpURLConnection={u->
            object:java.net.HttpURLConnection(u){
                val buf=java.io.ByteArrayOutputStream()
                override fun connect(){}
                override fun disconnect(){}
                override fun usingProxy()=false
                override fun getOutputStream()=buf
                override fun getResponseCode():Int{
                    val payload=buf.toString("UTF-8")
                    event("post",u.host,buf.size(),java.security.MessageDigest.getInstance("SHA-256").digest(buf.toByteArray()).joinToString(""){"%02x".format(it)},payload)
                    return if(mode=="429" && u.host.contains("google"))429 else 200
                }
                override fun getErrorStream()="rate limit".byteInputStream()
                override fun getInputStream():java.io.InputStream{
                    val answer=if(mode=="compass") JSONObject().put("type","chat").put("content","Kompas menunjukkan arah.").put("message","Kompas menunjukkan arah.")
                        else JSONObject().put("type","action").put("action","webSearch").put("target","peta bakau").put("details","")
                    val value=answer.toString()
                    val content=JSONObject().put("content",value)
                    val choice=JSONObject().put("message",content).put("delta",content)
                    val parts=JSONArray().put(JSONObject().put("text",value))
                    val candidate=JSONObject().put("content",JSONObject().put("parts",parts))
                    val out=JSONObject().put("candidates",JSONArray().put(candidate)).put("choices",JSONArray().put(choice)).toString()
                    val stream="streamGenerate" in u.path || JSONObject(buf.toString("UTF-8")).optBoolean("stream")
                    return (if(stream)"data: $out\\n\\ndata: [DONE]\\n\\n" else out).byteInputStream()
                }
            }
        }
        val brain=AiBrain(prefs,{GeminiProvider(it,transport)},{GroqProvider(it,transport)},{k,m->GroqProvider(k,transport,m)},{GeminiProvider(it,transport)})
'''+s[s.index('        field(app,"aiBrain")'):]
p.write_text(s)
for k,x,auth,status in csv.reader(open(sys.argv[2]),delimiter='\t'):
 a,*b=x.split(' | ')
 for l in (['main'] if b else ['activity','fragment']):
  print(json.dumps(dict(id=('click-' if not b else '')+k+'-'+l,lane=l,input=a,mode='compass' if b else 'off' if auth=='off' else status,answer=b[0] if b else '')))
