import sys,pathlib,json
p=pathlib.Path(sys.argv[1]);s=p.read_text()
s=s.replace('field(web,"searchWeb").set(web,lookup)','''com.example.asu.web.WebSearchClient.fetcher={ url ->
            event("url",url)
            if(mode=="backup" && "duckduckgo" in url) ""
            else if("bing.com" in url) """<li class="b_algo"><h2><a href="https://example.org/rotan">Peta rotan</a></h2></li>"""
            else """<a class="result__a" href="https://example.org/rotan">Peta rotan</a>"""
        }''')
s=s.replace('val job=withContext(Dispatchers.Main) {','for(message in input.split(" | ")){\n            val job=withContext(Dispatchers.Main) {').replace('.setText(input)','.setText(message)').replace('event("click",input)','event("click",message)').replace('delay(180)','delay(180)\n            }')
p.write_text(s.replace("job?.isCancelled","null"))
for k,x,m in [('preview','Tampilkan pratinjau: cari di web peta bakau','ok'),('go','cari di web peta bakau','ok'),('backup','cari di web peta bakau','backup'),('history','berapa hasil 68491 + 7 | Jelaskan fungsi kompas','compass'),('safe','hitung 68491 + 7 | Jelaskan fungsi kompas','compass'),('draft','Simulasikan pilihan draf “Tunas684”','ok'),('private','jumlahkan 73654 dan 8 dan cari di web peta bakau','429')]:
 for l in ['activity','fragment']:print(json.dumps(dict(id='click-'+k+'-'+l,lane=l,input=x,mode=m,answer='')))
