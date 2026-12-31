        check(events.any { it.getString(1)=="cut" && it.getString(5)==mode })
        scan(a,NoopChatListener)
        snapshot()
        phase="return"
        when(who) {
            "activity", "fragment" -> render(who)
            "connections" -> {
                val replica=Room.databaseBuilder(ctx,AppDatabase::class.java,name).build()
                try {
                    check(replica.openHelper.writableDatabase !== db.openHelper.writableDatabase)
                    val b=chat(replica)
                    event("connections",2)
                    coroutineScope {
                        listOf(a,b).map { async(Dispatchers.Default) {
                            it.publishWaitingResults(ctx,listener)
                        } }.awaitAll()
                    }
                } finally { replica.close() }
            }
            "unavailable" -> {
                val absent=object:ChatOrchestratorListener by listener {
                    override fun readyForResult()=false
                }
                a.publishWaitingResults(ctx,absent)
                snapshot()
                phase="available"
                a.publishWaitingResults(ctx,listener)
            }
            else -> {
                if(who=="session") check(prefs.rotateChatHistorySession())
                if(who=="profile") check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
                if(who=="tamper") {
                    val row=db.plannerDao().getAllTasks().single()
                    val steps=row.parseSteps()
                    check(steps[0].result.contains("example.org"))
                    steps[0].result=steps[0].result.replace("example.org","changed.invalid")
                    check(db.plannerDao().compareAndSet(row,row.copy(stepsJson=PlannerEntity.serializeSteps(steps)))==1)
                }
                ambiguous=who=="ack"
                a.publishWaitingResults(ctx,listener)
                ambiguous=false
            }
        }
        snapshot()
        phase="repeat"
        close()
        reopen()
        chat().publishWaitingResults(ctx,listener)
        snapshot()
    }

    private suspend fun render(who:String) {
        lateinit var recipient:ChatOrchestratorListener
        lateinit var recycler:RecyclerView
        lateinit var again:()->Unit
        lateinit var finish:()->Unit
        withContext(Dispatchers.Main) {
            if(who=="activity") {
                val controller=Robolectric.buildActivity(ChatActivity::class.java).setup()
                val view=controller.get()
                recipient=view
                recycler=view.findViewById(R.id.chatRecyclerView)
                again={controller.pause().resume();Unit}
                finish={controller.pause().stop().destroy();Unit}
            } else {
                val controller=Robolectric.buildActivity(AppCompatActivity::class.java)
                val host=controller.get()
                host.setTheme(R.style.Theme_Asu)
                controller.setup()
                val view=ChatFragment()
                host.supportFragmentManager.beginTransaction().replace(android.R.id.content,view).commitNow()
                recipient=view
                recycler=view.requireView().findViewById(R.id.chatRecyclerView)
                again={controller.pause().resume();Unit}
                finish={controller.pause().stop().destroy();Unit}
            }
            event("ready",who,recipient.readyForResult())
        }
        val url="https://example.org/r-kenari"
        suspend fun read(label:String) {
            val until=System.nanoTime()+5_000_000_000L
            while(System.nanoTime()<until && withContext(Dispatchers.Main) {
                (recycler.adapter as ChatAdapter).currentList.none { url in it.text }
            }) delay(5)
            delay(80)
            withContext(Dispatchers.Main) {
                fun exact(v:Int)=View.MeasureSpec.makeMeasureSpec(v,View.MeasureSpec.EXACTLY)
                recycler.measure(exact(1080),exact(1800))
                recycler.layout(0,0,1080,1800)
                val list=(recycler.adapter as ChatAdapter).currentList
                val items=list.filter { !it.isUser && url in it.text }
                val shown=(0 until recycler.childCount).mapNotNull {
                    recycler.getChildAt(it).findViewById<android.widget.TextView>(R.id.tvMessage)
                }.filter { it.isShown && url in it.text.toString() }
                event("view",who,label,items.size,shown.size,items.map { it.text },recycler.isAttachedToWindow)
            }
        }
        try {
            read("first")
            withContext(Dispatchers.Main) { again() }
            read("again")
        } finally {
            withContext(Dispatchers.Main) { finish(); event("closed",recipient.readyForResult()) }
        }
    }
}
