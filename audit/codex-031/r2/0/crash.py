from pathlib import Path
import sys
p=Path(sys.argv[1])
s=p.read_text().replace('sdk=[33]','sdk=[35]')
s=s.replace('name="synthetic-"+System.nanoTime()+".db"', '''name="case.db"
        val store=File(System.getenv("CASE20")!!)
        val dir=ctx.getDatabasePath(name).parentFile!!
        dir.mkdirs()
        val target=File(store,"db")
        if(!target.exists()) check(dir.renameTo(target)) else check(dir.listFiles().orEmpty().isEmpty() && dir.delete())
        java.nio.file.Files.createSymbolicLink(dir.toPath(),target.toPath())
        val pref=ctx.getSharedPreferences("asu_user_prefs",0)
        val stamp=File(ctx.noBackupFilesDir,"dispatch-revision")
        if(System.getenv("READ20")=="yes"){
          for(pname in listOf("asu_user_prefs","dispatch_control","dispatch_recovery")){
          val data=java.io.ObjectInputStream(File(store,pname).inputStream()).use{it.readObject()} as Map<String,Any>
          val edit=ctx.getSharedPreferences(pname,0).edit().clear()
          for((k,v) in data) when(v){
             is String->edit.putString(k,v)
             is Long->edit.putLong(k,v)
             is Boolean->edit.putBoolean(k,v)
             is Int->edit.putInt(k,v)
             is Float->edit.putFloat(k,v)
             is Set<*>->edit.putStringSet(k,v as Set<String>)
          }
          check(edit.commit()) }
          File(store,"stamp").copyTo(stamp,true)
        }''')
s=s.replace('if(who=="claimed") event("committed",raw.commitSearch(expected,next))','''if(who=="claimed") check(raw.commitSearch(expected,next)==1)
                val store=File(System.getenv("CASE20")!!)
                for(pname in listOf("asu_user_prefs","dispatch_control","dispatch_recovery")) java.io.ObjectOutputStream(File(store,pname).outputStream()).use{it.writeObject(HashMap(ctx.getSharedPreferences(pname,0).all))}
                File(ctx.noBackupFilesDir,"dispatch-revision").copyTo(File(store,"stamp"))
                File(store,"proof").writeText("pid="+java.lang.management.ManagementFactory.getRuntimeMXBean().name.substringBefore("@")+" "+who+" beforeTake")
                Runtime.getRuntime().halt(73)''')
s=s.replace('try { app.handleMessage(goal,ctx,listener)', 'if(System.getenv("READ20")!="yes"){ try { app.handleMessage(goal,ctx,listener)').replace('        suspend fun snapshot()', '        }\n        suspend fun snapshot()')
p.write_text(s)
