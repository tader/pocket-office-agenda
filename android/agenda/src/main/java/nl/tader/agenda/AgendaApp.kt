package nl.tader.agenda

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Engine
import org.json.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Width in dp of the calendar-colour bullet slot before an entry's time or task marker. */
private const val BULLET_WIDTH=12f

class AgendaApp(private val database:String="pocket.sqlite",private val documentId:Long?=null):EpocApp {
 override val name="Agenda"
 override fun create(host:EpocHost):View {
  val book=AgendaBook(host,database,documentId)
  host.commands(book.menuCommands())
  return host.shell(name,book,listOf("agenda.view","agenda.today","agenda.go-to").map{book.command(it)},book)
 }
}

/** One drawing surface: touch and the keyboard share the same cursor. */
private class AgendaBook(val host:EpocHost,database:String,private var requestedDocument:Long?):View(host.activity),FeedbackContextProvider,AgentContextProvider,SyncRefreshProvider,EpocCommandProvider,EpocStatusProvider{
 override fun agentContext():JSONObject {val entry=selectedEntry?.let{entries.optJSONObject(it)};return JSONObject().put("kind","agenda").put("view",viewMode).put("label",entry?.optString("text")?.takeIf{it.isNotBlank()}?:Ui.date(date)).put("refs",JSONObject().put("documentId",if(requestedDocument==null)JSONObject.NULL else documentId).put("entryId",entry?.optString("id")?:"").put("date",date.toString()).put("time",if(timed)String.format(java.util.Locale.ROOT,"%02d:%02d",minute/60,minute%60)else"").put("timeZone",java.time.ZoneId.systemDefault().id).put("sourceId",entry?.optJSONObject("external")?.optString("sourceId")?:"").put("calendarId",entry?.optJSONObject("external")?.optString("calendarId")?:"").put("eventId",entry?.optJSONObject("external")?.optString("eventId")?:"").put("version",entry?.optJSONObject("external")?.optString("version")?:"")).put("excerpt",entry?.optString("text")?.take(16000)?:"")}
 override fun feedbackContext()=JSONObject().put("documentId",documentId).put("date",date.toString()).put("entryIndex",selectedEntry?:-1).put("timed",timed).put("minute",minute).put("firstVisible",firstVisible).put("view",viewMode).put("firstHour",dayStartHour).put("dayScroll",JSONArray(dayScroll.toList())).put("calendars",calendarFilter.context())

 private val commands by lazy { listOf(
  EpocCommand("Nieuwe afspraak",id="agenda.new",shortcutKey=KeyEvent.KEYCODE_N,shortcutLabel="Ctrl+N",enabledNow={requestedDocument!=null||(0 until calendarSources.length()).any{calendarSources.getJSONObject(it).optBoolean("canWrite")}}){edit()},
  EpocCommand("Bewerken",id="agenda.edit",group="Bewerken",shortcutLabel="Enter",enabledNow={selectedEntry!=null}){editSelected()},
  EpocCommand("Verwijderen",id="agenda.delete",group="Bewerken",shortcutKey=KeyEvent.KEYCODE_D,shortcutLabel="Delete / Ctrl+D",enabledNow={selectedEntry!=null}){removeSelected()},
  EpocCommand("Doorstrepen / herstellen",id="agenda.cross-out",group="Bewerken",shortcutLabel="Spatie",enabledNow={selectedEntry!=null}){crossOut()},
  EpocCommand("Hele dag / tijdstip",id="agenda.time-mode",group="Bewerken",shortcutLabel="Tab",enabledNow={viewMode!="year"},checkedNow={timed}){toggleTime()},
  EpocCommand("Tijdstip eerder / later",id="agenda.change-time",group="Bewerken",shortcutLabel="− / +",enabledNow={viewMode!="year"}){changeTime(30)},
  EpocCommand("Wissel weergave",id="agenda.view",group="Beeld",menuPath=listOf("Weergave")){chooseView()},
  EpocCommand("Dagweergave",id="agenda.day",group="Beeld",menuPath=listOf("Weergave"),shortcutKey=KeyEvent.KEYCODE_1,shortcutLabel="Ctrl+1",checkedNow={dayView}){showDay(true)},
  EpocCommand("Weekweergave",id="agenda.week",group="Beeld",menuPath=listOf("Weergave"),shortcutKey=KeyEvent.KEYCODE_2,shortcutLabel="Ctrl+2",checkedNow={viewMode=="week"}){showDay(false)},
  EpocCommand("Busy view",id="agenda.busy",group="Beeld",menuPath=listOf("Wissel weergave"),shortcutKey=KeyEvent.KEYCODE_3,shortcutLabel="Ctrl+3",checkedNow={viewMode=="busy"}){showView("busy")},
  EpocCommand("Year planner",id="agenda.year",group="Beeld",menuPath=listOf("Wissel weergave"),shortcutKey=KeyEvent.KEYCODE_4,shortcutLabel="Ctrl+4",checkedNow={viewMode=="year"}){showView("year")},
  EpocCommand("Busy view preferences…",id="agenda.busy-preferences",group="Extra",enabledNow={viewMode=="busy"}){busyPreferences()},
  EpocCommand("Vandaag",id="agenda.today",group="Beeld",menuPath=listOf("Navigatie")){go(LocalDate.now())},
  EpocCommand("Ga naar",id="agenda.go-to",group="Beeld",menuPath=listOf("Navigatie")){DateChooser.show(host.activity,date){go(it)}},
  EpocCommand("Vorige periode",id="agenda.previous",group="Beeld",menuPath=listOf("Navigatie"),shortcutLabel="PgUp"){period(-1)},
  EpocCommand("Volgende periode",id="agenda.next",group="Beeld",menuPath=listOf("Navigatie"),shortcutLabel="PgDn"){period(1)},
  EpocCommand("Kalenders…",id="agenda.calendars",group="Beeld",menuPath=listOf("Kalenders")){selectCalendars()},
  EpocCommand("Kalendersets…",id="agenda.calendar-sets",group="Beeld",menuPath=listOf("Kalenders")){manageCalendars()},
  EpocCommand(UiStyle.label("Show calendar names","Kalendernamen tonen"),id="agenda.calendar-names",group="Beeld",menuPath=listOf("Kalenders"),checkedNow={showCalendarNames}){showCalendarNames=!showCalendarNames;preferences.edit().putBoolean("calendar-prefix",showCalendarNames).apply();invalidate()},
  EpocCommand("Agenda-opdrachten",id="agenda.commands",group="Extra"){showCommands()}
 ) }
 override fun menuOrder()=AppMenus.order("Agenda")
 override fun menuCommands()=commands
 fun command(id:String)=commands.single{it.id==id}
 override fun statusText():CharSequence=if(requestedDocument==null&&loaded&&calendarSources.length()==0)UiStyle.label("No synced calendars. Use Calendars to select or create an offline calendar.","Geen gekoppelde kalenders. Kies Kalenders om een offline kalender te openen of maken.")else OfficeUpdates.status()

 private val preferences=context.getSharedPreferences("agenda-view",0)
 private var viewMode=preferences.getString("mode",null)?:if(preferences.getBoolean("day",false))"day" else "week"
 private val dayView get()=viewMode=="day"
 private val overview get()=viewMode=="busy"||viewMode=="year"
 private var overviewIndex=emptyMap<LocalDate,List<AgendaOverview.Span>>()
 private val overviewWorker=AgendaOverview.worker
 private var busyPageStart=LocalDate.now().let{it.minusDays((it.dayOfWeek.value-1).toLong())}
 private var lastOverviewTap:Pair<LocalDate,Int?>?=null
 private var overviewVersion=0
 private var overviewLoading=false
 private var detailsTop=Float.MAX_VALUE
 private var detailsScroll=0f
 private var detailsMaxScroll=0f
 private var detailsDate:LocalDate?=null
 private var detailsGesture=false
 private var detailsTouchY=0f
 private var detailsTouchScroll=0f
 private fun scrollDetails(delta:Float){detailsScroll=(detailsScroll+delta).coerceIn(0f,detailsMaxScroll);invalidate()}
 override fun onGenericMotionEvent(event:MotionEvent):Boolean {
  if(overview&&event.action==MotionEvent.ACTION_SCROLL&&event.y>=detailsTop){scrollDetails(-event.getAxisValue(MotionEvent.AXIS_VSCROLL)*dp(36f));return true}
  return super.onGenericMotionEvent(event)
 }
 private var busyStart=preferences.getInt("busy-start",7)
 private var busyEnd=preferences.getInt("busy-end",21)
 private var workStart=preferences.getInt("work-start",9)
 private var workEnd=preferences.getInt("work-end",17)
 private var showDone=preferences.getBoolean("busy-done",true)
 /** Prefix entry titles with "[calendar] " when several calendars are shown. */
 private var showCalendarNames=preferences.getBoolean("calendar-prefix",true)
 private data class OverviewHit(val rect:RectF,val date:LocalDate,val at:Int?)
 private val overviewHits=mutableListOf<OverviewHit>()
 private fun rebuildOverview(){
  overviewLoading=true
  overviewIndex=emptyMap()
  val snapshot=JSONArray();for(i in 0 until entries.length()){val e=entries.getJSONObject(i);if(requestedDocument!=null||calendarFilter.accepts(e))snapshot.put(JSONObject(e.toString()).put("overviewIndex",i).put("overviewZone",calendarSource(e.optJSONObject("external")?.optString("sourceId").orEmpty())?.optString("timezone","UTC")?:"UTC"))}
  val version=++overviewVersion
  overviewWorker.execute{val index=AgendaOverview.index(snapshot).mapValues{(_,spans)->spans.map{it.copy(index=snapshot.getJSONObject(it.index).getInt("overviewIndex"))}};post{if(version==overviewVersion){overviewIndex=index;overviewLoading=false;invalidate()}}}
 }
 private var dayStartHour=6
 private val dayScroll=floatArrayOf(0f,0f)
 private val dayMaxScroll=floatArrayOf(0f,0f)
 private var dayAutoScroll=true
 private var dayRuleWidth=-1f
 private var dayRulePoints=FloatArray(0)
 private data class DayHit(val rect:RectF,val index:Int?,val at:Int?)
 private val dayHits=mutableListOf<DayHit>()
 private data class DayStop(val index:Int?,val at:Int?)
 private var touchY=0f
 private var touchScroll=0f
 private var touchColumn=0
 private var dragged=false
 private val engine=Engine(context,database)
 private var entries=JSONArray()
 private var calendarSources=JSONArray()
 private var calendarCommands=JSONArray()
 private var documentId=0L
 private var offlineCalendars=JSONArray()
 private var appearances=JSONArray()
 private var allCalendars=false
 private var editingPopup=false
 private var reloadGeneration=0
 private var reloadSelection:String?=null
 private var loaded=false
 private var queuedText=""
 var date:LocalDate=LocalDate.now();private set
 private var selectedEntry:Int?=null
 private var timed=false
 private var minute=9*60
 private var pendingAccent=0
 private var firstVisible=0
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 private val paper get()=UiStyle.current().paper
 private val ink get()=UiStyle.current().ink
 private val hits=mutableListOf<Pair<RectF,Pair<LocalDate,Int?>>>()
 private val locale get()=Ui.locale()
 private val dayFormat get()=DateTimeFormatter.ofPattern("EEE",locale)
 private val monthFormat get()=DateTimeFormatter.ofPattern("LLLL yyyy",locale)
 private val scale=resources.displayMetrics.density
 private fun dp(v:Float)=v*scale
 /** Filled calendar-colour bullet in a [BULLET_WIDTH] dp slot starting at [x], centred on [cy]; outlined in paper on a selected row. */
 private fun bullet(canvas:Canvas,x:Float,cy:Float,c:Int,selected:Boolean){val r=dp(4f);paint.style=Paint.Style.FILL;paint.color=c;canvas.drawCircle(x+dp(BULLET_WIDTH/2f),cy,r,paint);if(selected){paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(1f);paint.color=paper;canvas.drawCircle(x+dp(BULLET_WIDTH/2f),cy,r,paint);paint.style=Paint.Style.FILL}}
 init {
  descriptionUi("Agenda weekboek")
  isFocusable=true;isFocusableInTouchMode=true;setBackgroundColor(paper)
  reload();Ui.watch(this,"agenda-locale"){invalidate()};UiStyle.watch(this,"agenda-theme"){setBackgroundColor(paper);invalidate()}

 }
 override fun onAttachedToWindow(){super.onAttachedToWindow();if(loaded)reload();requestFocus()}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);dayAutoScroll=true}
 private val calendarFilter=AgendaCalendars(context,engine,{host.error(it)},{selectedEntry=null;firstVisible=0;dayAutoScroll=true;rebuildOverview();invalidate()})
 fun selectCalendars(){
  val choices=listOf(UiStyle.label("Synced calendars","Gekoppelde kalenders"),UiStyle.label("All calendars","Alle kalenders"),UiStyle.label("Choose visible calendars…","Zichtbare kalenders…"),UiStyle.label("Calendar colors…","Kalenderkleuren…"),UiStyle.label("New offline calendar…","Nieuwe offline kalender…"))+(0 until offlineCalendars.length()).map{offlineCalendars.getJSONObject(it).optString("label")}
  EpocDialogBuilder(context).titleUi("Kalenders").setItems(choices.toTypedArray()){_,n->when(n){
   0->{requestedDocument=null;allCalendars=false;calendarFilter.reset();reload()}
   1->{requestedDocument=null;allCalendars=true;calendarFilter.reset();reload()}
   2->{requestedDocument=null;allCalendars=true;calendarFilter.select();reload()}
   3->chooseColor()
   4->{val name=EditText(context);EpocDialogBuilder(context).setTitle(UiStyle.label("Offline calendar name","Naam offline kalender")).setView(name).positiveUi("Bewaren"){_,_->engine.call(JSONObject().put("op","office_calendar_create_local").put("title",name.text.toString()),{v->requestedDocument=(v as JSONObject).getLong("documentId");reload()},{host.error(it)})}.negativeUi("Annuleren",null).showUi()}
   else->{requestedDocument=offlineCalendars.getJSONObject(n-5).getLong("documentId");reload()}
  }}.negativeUi("Annuleren",null).showUi()
 }
 private fun calendarTitle(e:JSONObject):String{
  val key=e.optString("calendarKey");val label=(0 until calendarSources.length()).map{calendarSources.getJSONObject(it)}.firstOrNull{it.optString("sourceId")==key}?.optString("label")?:(0 until offlineCalendars.length()).map{offlineCalendars.getJSONObject(it)}.firstOrNull{it.optString("calendarKey")==key}?.optString("label")
  return if(showCalendarNames&&(calendarSources.length()>1||e.has("offlineDocumentId"))&&!label.isNullOrBlank())"[$label] "+entryTitle(e)else entryTitle(e)
 }
 private fun color(key:String):Int{
  val custom=(0 until appearances.length()).map{appearances.getJSONObject(it)}.firstOrNull{it.optString("calendarKey")==key}?.optString("color").orEmpty()
  return try{if(custom.isNotEmpty())Color.parseColor(custom)else intArrayOf(0xff0072b2.toInt(),0xffd55e00.toInt(),0xff009e73.toInt(),0xffcc79a7.toInt(),0xff7b61a8.toInt(),0xffb58900.toInt(),0xff56b4e9.toInt(),0xff996633.toInt())[(key.hashCode()and Int.MAX_VALUE)%8]}catch(_:Exception){ink}
 }
 private fun swatches(labels:List<String>,tint:(Int)->Int?)=object:ArrayAdapter<String>(context,android.R.layout.simple_list_item_1,labels){
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View=super.getView(position,convertView,parent).also{v->if(v is TextView){v.setTextColor(ink);val drawable=tint(position)?.let{value->GradientDrawable().apply{setColor(value);setStroke(dp(1f).toInt().coerceAtLeast(1),ink);setSize(dp(14f).toInt(),dp(14f).toInt())}};v.setCompoundDrawablesWithIntrinsicBounds(drawable,null,null,null);v.compoundDrawablePadding=dp(8f).toInt()}}
 }
 private fun chooseColor(){
  val rows=(0 until calendarSources.length()).map{calendarSources.getJSONObject(it).optString("sourceId") to calendarSources.getJSONObject(it).optString("label")}+(0 until offlineCalendars.length()).map{offlineCalendars.getJSONObject(it).optString("calendarKey") to offlineCalendars.getJSONObject(it).optString("label")}
  val adapter=swatches(rows.map{it.second}){color(rows[it].first)}
  EpocDialogBuilder(context).setTitle(UiStyle.label("Calendar colors","Kalenderkleuren")).setAdapter(adapter){_,index->showColorPalette(rows[index].first,rows[index].second)}.showUi()
 }
 private fun showColorPalette(key:String,title:String){
  val colors=listOf("","#0072B2","#D55E00","#009E73","#CC79A7","#7B61A8","#B58900","#56B4E9","#996633")
  val names=listOf(UiStyle.label("Automatic","Automatisch"),UiStyle.label("Blue","Blauw"),UiStyle.label("Orange","Oranje"),UiStyle.label("Green","Groen"),UiStyle.label("Pink","Roze"),UiStyle.label("Purple","Paars"),UiStyle.label("Gold","Goud"),UiStyle.label("Sky blue","Lichtblauw"),UiStyle.label("Brown","Bruin"),UiStyle.label("Custom…","Aangepast…"))
  val adapter=swatches(names){n->colors.getOrNull(n)?.takeIf{it.isNotEmpty()}?.let{Color.parseColor(it)}}
  fun save(value:String){engine.call(JSONObject().put("op","office_calendar_color").put("calendarKey",key).put("color",value),{reload()},{host.error(it)})}
  EpocDialogBuilder(context).setTitle(title).setAdapter(adapter){_,pick->
   if(pick<colors.size)save(colors[pick])else{
    val field=EditText(context).apply{hint="#RRGGBB"}
    EpocDialogBuilder(context).setTitle(UiStyle.label("Calendar color","Kalenderkleur")).setView(field).positiveUi("Bewaren"){_,_->save(field.text.toString())}.negativeUi("Annuleren",null).showUi()
   }
  }.showUi()
 }
 fun manageCalendars()=calendarFilter.manage()
 private fun items(d:LocalDate):List<Int> = (0 until entries.length()).filter { i->
  val e=entries.getJSONObject(i)
  (requestedDocument!=null||calendarFilter.accepts(e))&&(e.optString("date")==d.toString() || (e.optBoolean("task")&&!e.optBoolean("done")&&e.optString("date")<d.toString()&&d==LocalDate.now()))
 }.sortedWith(compareBy({entries.getJSONObject(it).optString("time")},{it}))
 override fun refreshFromSync(){if(!editingPopup)reload()}
 private fun reload(preferredId:String?=null){if(preferredId!=null)reloadSelection=preferredId;val version=++reloadGeneration;val selectedId=reloadSelection?:selectedEntry?.let{entries.optJSONObject(it)?.optString("id")}
  val request=JSONObject().put("op","office_calendar_view").put("includeOffline",allCalendars);requestedDocument?.let{request.put("documentId",it)}
  engine.call(request,{value->if(version!=reloadGeneration||editingPopup)return@call
   val view=value as JSONObject;documentId=view.optLong("documentId",0);tag=if(requestedDocument!=null)DocumentSession(documentId)else null;offlineCalendars=view.optJSONArray("offlineCalendars")?:JSONArray();appearances=view.optJSONArray("appearances")?:JSONArray();entries=view.getJSONArray("entries");calendarSources=view.getJSONArray("sources");calendarCommands=view.getJSONArray("commands");calendarFilter.load(calendarSources)
   selectedEntry=(0 until entries.length()).firstOrNull{(entries.getJSONObject(it).optString("id")==selectedId||entries.getJSONObject(it).optString("calendarCommand")==selectedId)}?:run{val commandId=selectedId?.removePrefix("calendar-command:");val command=(0 until calendarCommands.length()).map{calendarCommands.getJSONObject(it)}.firstOrNull{it.optString("id")==commandId}?.getJSONObject("payload");if(command==null)null else (0 until entries.length()).firstOrNull{val ext=entries.getJSONObject(it).optJSONObject("external");ext!=null&&ext.optString("sourceId")==command.optString("sourceId")&&ext.optString("eventId")==command.optJSONObject("outcome")?.optString("resourceId")}};selectedEntry?.let{val t=parse(entries.getJSONObject(it).optString("time"));if((t!=null)!=timed||(t!=null&&t!=minute)||reloadSelection!=null)dayAutoScroll=true;timed=t!=null;if(t!=null)minute=t};if(overview)selectedEntry=null;reloadSelection=null;loaded=true;rebuildOverview();invalidate();if(queuedText.isNotEmpty()){val seed=queuedText;queuedText="";edit(seed)}
  },{host.error(it)})
 }
 private fun storedEntry(entry:JSONObject)=JSONObject(entry.toString()).apply{remove("calendarKey");remove("offlineDocumentId")}
 private fun put(entry:JSONObject,baseline:JSONObject?=null){val r=JSONObject().put("op","agenda_put").put("documentId",entry.optLong("offlineDocumentId",documentId)).put("entry",storedEntry(entry));if(baseline!=null)r.put("baseline",storedEntry(baseline))
  engine.call(r,{value->val result=value as JSONObject;if(result.optBoolean("conflict"))EpocNotifications.show(context,Ui.text("Beide versies bewaard: conflict lokaal"),persistent=true,app="Agenda");reload(result.optJSONObject("entry")?.optString("id"))},{host.error(it);reload()})
 }

 fun go(d:LocalDate){if(d<busyPageStart||d>=busyPageStart.plusDays(28))busyPageStart=d.minusDays((d.dayOfWeek.value-1).toLong());date=d;selectedEntry=null;firstVisible=0;dayScroll.fill(0f);dayAutoScroll=true;requestFocus();invalidate()}
 fun week(delta:Int)=go(date.plusWeeks(delta.toLong()))
 fun period(delta:Int){go(when(viewMode){"day"->date.plusDays(delta.toLong());"busy"->date.plusWeeks(4L*delta);"year"->date.plusYears(delta.toLong());else->date.plusWeeks(delta.toLong())})}
 fun showDay(value:Boolean)=showView(if(value)"day"else"week")
 private fun showView(mode:String){if(mode=="year")timed=false;lastOverviewTap=null;if(mode=="busy")busyPageStart=date.minusDays((date.dayOfWeek.value-1).toLong());viewMode=mode;preferences.edit().putString("mode",mode).putBoolean("day",dayView).apply();if(overview)selectedEntry=null;dayScroll.fill(0f);dayAutoScroll=true;requestFocus();invalidate()}
 fun chooseView(){val modes=listOf("day","week","busy","year");EpocDialogBuilder(context).setTitle(UiStyle.label("View","Weergave")).setSingleChoiceItems(arrayOf(UiStyle.label("Day (Ctrl+1)","Dag (Ctrl+1)"),UiStyle.label("Week (Ctrl+2)","Week (Ctrl+2)"),UiStyle.label("Busy (Ctrl+3)","Bezetting (Ctrl+3)"),UiStyle.label("Year planner (Ctrl+4)","Jaarplanner (Ctrl+4)")),modes.indexOf(viewMode)){dialog,n->showView(modes[n]);dialog.dismiss()}.negativeUi("Annuleren",null).showUi()}
 private fun busyPreferences(){
  val root=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(16,0,16,0)}
  fun hour(label:String,value:Int)=EditText(context).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER;setText(value.toString());root.addView(TextView(context).apply{text=label});root.addView(this)}
  val start=hour(UiStyle.label("Display from (hour)","Tonen vanaf (uur)"),busyStart);val end=hour(UiStyle.label("Display until (hour)","Tonen tot (uur)"),busyEnd);val ws=hour(UiStyle.label("Work from","Werk vanaf"),workStart);val we=hour(UiStyle.label("Work until","Werk tot"),workEnd)
  val done=CheckBox(context).apply{text=UiStyle.label("Show crossed-out entries","Doorgestreepte vermeldingen tonen");isChecked=showDone;root.addView(this)}
  EpocDialogBuilder(context).setTitle(UiStyle.label("Busy view preferences","Bezettingsweergave" )).setView(root).positiveUi("Bewaren"){_,_->val a=start.text.toString().toIntOrNull();val b=end.text.toString().toIntOrNull();val c=ws.text.toString().toIntOrNull();val d=we.text.toString().toIntOrNull();if(a==null||b==null||c==null||d==null||a !in 0..23||b !in 1..24||a>=b||c !in 0..23||d !in 1..24||c>=d){host.error(UiStyle.label("Enter valid hour ranges (0–24)","Vul geldige uren in (0–24)"));return@positiveUi};busyStart=a;busyEnd=b;workStart=c;workEnd=d;showDone=done.isChecked;preferences.edit().putInt("busy-start",a).putInt("busy-end",b).putInt("work-start",c).putInt("work-end",d).putBoolean("busy-done",showDone).apply();invalidate()}.negativeUi("Annuleren",null).showUi()
 }
 fun toggleTime(){timed=!timed;selectedEntry=null;dayAutoScroll=true;invalidate()}
 fun changeTime(delta:Int){timed=true;minute=(minute+delta).coerceIn(if(viewMode=="busy")busyStart*60 else 0,if(viewMode=="busy")busyEnd*60-30 else 23*60+59);selectedEntry=null;dayAutoScroll=true;invalidate()}
 fun crossOut(){selectedEntry?.let{if(entries.getJSONObject(it).has("calendarCommand")){showCommand(entries.getJSONObject(it).getString("calendarCommand"));return};val old=JSONObject(entries.getJSONObject(it).toString());val e=JSONObject(old.toString()).put("done",!old.optBoolean("done"));entries.put(it,e);invalidate();if(e.has("external"))engine.call(JSONObject().put("op","office_calendar_mark").put("eventId",e.getString("id")).put("done",e.optBoolean("done")),{reload()},{host.error(it)})else put(e,old)}}
 fun removeSelected(){val e=selectedEntry?.let{JSONObject(entries.getJSONObject(it).toString())}?:return
  if(e.has("calendarCommand")){showCommand(e.getString("calendarCommand"));return}
  if(e.has("external")){
   val ext=e.getJSONObject("external");if(!canWrite(ext)){host.error("Schrijven is niet toegestaan voor deze kalender.");return}
   val identity=java.util.UUID.randomUUID().toString()
   EpocDialogBuilder(context).titleUi("Bij aanbieder verwijderen?").setMessage(e.optString("title")).negativeUi("Nee",null).positiveUi("Ja"){_,_->submit(JSONObject().put("sourceId",ext.getString("sourceId")).put("action","delete").put("target",e.getString("id")).put("version",ext.getString("version")),identity)}.showUi();return
  }
  EpocDialogBuilder(context).titleUi("%1\$s verwijderen?",e.optString("title")).negativeUi("Nee",null).positiveUi("Ja"){_,_->engine.call(JSONObject().put("op","agenda_delete").put("documentId",e.optLong("offlineDocumentId",documentId)).put("entry",storedEntry(e)).put("baseline",storedEntry(e)),{selectedEntry=null;reload()},{host.error(it)})}.showUi()
 }
 fun editSelected(){edit("",selectedEntry)}
 private fun time(value:Int)="%02d:%02d".format(Locale.ROOT,value/60,value%60)
 private fun parse(value:String):Int? {val p=value.trim().split(':');if(p.size!=2)return null;val h=p[0].toIntOrNull()?:return null;val m=p[1].toIntOrNull()?:return null;return if(h in 0..23&&m in 0..59)h*60+m else null}
 private fun select(d:LocalDate,index:Int?){dayAutoScroll=true;if(date!=d)firstVisible=0;date=d;selectedEntry=index;index?.let{val t=parse(entries.getJSONObject(it).optString("time"));timed=t!=null;if(t!=null)minute=t};requestFocus();invalidate()}
 private fun move(delta:Int){if(dayView){moveDay(delta);return};val list=items(date);val index=selectedEntry?.let{list.indexOf(it)}?:list.size;val next=index+delta
  when {next<0->{date=date.minusDays(1);firstVisible=0;selectedEntry=null}
   next>list.size->{date=date.plusDays(1);firstVisible=0;selectedEntry=items(date).firstOrNull()}
   else->selectedEntry=list.getOrNull(next)}
  selectedEntry?.let{val t=parse(entries.getJSONObject(it).optString("time"));timed=t!=null;if(t!=null)minute=t}
  invalidate()
 }
 override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
  if(event.isCtrlPressed||event.isMetaPressed)return super.onKeyDown(keyCode,event)
  if(overview&&event.isShiftPressed&&keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)){scrollDetails((if(keyCode==KeyEvent.KEYCODE_DPAD_UP)-1 else 1)*dp(18f)*resources.configuration.fontScale);return true}
  if(viewMode=="year"&&keyCode in listOf(KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_MINUS,KeyEvent.KEYCODE_PLUS,KeyEvent.KEYCODE_EQUALS))return super.onKeyDown(keyCode,event)
  if(overview){when(keyCode){
   KeyEvent.KEYCODE_DPAD_LEFT->{go(date.minusDays(1));return true}
   KeyEvent.KEYCODE_DPAD_RIGHT->{go(date.plusDays(1));return true}
   KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN->{val delta=if(keyCode==KeyEvent.KEYCODE_DPAD_UP)-1 else 1;if(viewMode=="year")go(date.plusMonths(delta.toLong()))else changeTime(delta*30);return true}
   KeyEvent.KEYCODE_ENTER->{showView("day");return true}
   KeyEvent.KEYCODE_SPACE,KeyEvent.KEYCODE_FORWARD_DEL->return true
  }}
  when(keyCode){
   KeyEvent.KEYCODE_DPAD_LEFT->{go(date.minusDays(1));return true}
   KeyEvent.KEYCODE_DPAD_RIGHT->{go(date.plusDays(1));return true}
   KeyEvent.KEYCODE_DPAD_UP->{move(-1);return true}
   KeyEvent.KEYCODE_DPAD_DOWN->{move(1);return true}
   KeyEvent.KEYCODE_PAGE_UP->{period(-1);return true}
   KeyEvent.KEYCODE_PAGE_DOWN->{period(1);return true}
   KeyEvent.KEYCODE_TAB->{toggleTime();return true}
   KeyEvent.KEYCODE_MINUS->{changeTime(-30);return true}
   KeyEvent.KEYCODE_PLUS,KeyEvent.KEYCODE_EQUALS->{changeTime(30);return true}
   KeyEvent.KEYCODE_FORWARD_DEL->{removeSelected();return true}
   KeyEvent.KEYCODE_ENTER->{editSelected();return true}
   KeyEvent.KEYCODE_SPACE->if(selectedEntry!=null){crossOut();return true}
  }
  val unicode=event.unicodeChar
  if(unicode and KeyCharacterMap.COMBINING_ACCENT != 0){pendingAccent=unicode and KeyCharacterMap.COMBINING_ACCENT_MASK;return true}
  if(unicode!=0&&!Character.isISOControl(unicode)){
   val accent=pendingAccent;pendingAccent=0
   val combined=if(accent!=0)KeyCharacterMap.getDeadChar(accent,unicode)else 0
   val seed=if(combined!=0)String(Character.toChars(combined))else (if(accent!=0)String(Character.toChars(accent))else "")+String(Character.toChars(unicode))
   if(loaded)edit(seed)else queuedText+=seed;return true
  }
  return super.onKeyDown(keyCode,event)
 }
 private fun dayStops():List<DayStop>{
  val list=items(date);val all=list.filter{parse(entries.getJSONObject(it).optString("time"))==null}.map{DayStop(it,null)}
  val timedStops=list.mapNotNull{index->parse(entries.getJSONObject(index).optString("time"))?.let{DayStop(index,it)}}
  return all+DayStop(null,null)+(timedStops+(0..47).map{DayStop(null,it*30)}).sortedWith(compareBy<DayStop>({it.at},{it.index==null},{it.index?:0}))
 }
 private fun moveDay(delta:Int){
  val stops=dayStops();val current=stops.indexOfFirst{if(selectedEntry!=null)it.index==selectedEntry else it.index==null&&it.at==if(timed)minute else null}
  val position=if(current>=0)current else stops.indexOfLast{(it.at?:-1)<if(timed)minute else -1}.coerceAtLeast(0)
  val next=position+delta
  val stop=if(next<0){date=date.minusDays(1);dayScroll.fill(0f);dayStops().last()}else if(next>=stops.size){date=date.plusDays(1);dayScroll.fill(0f);dayStops().first()}else stops[next]
  selectedEntry=stop.index;timed=stop.at!=null;stop.at?.let{minute=it};dayAutoScroll=true;invalidate()
 }
 override fun onTouchEvent(event:MotionEvent):Boolean {
  if(overview){
   if(event.action==MotionEvent.ACTION_DOWN){detailsGesture=event.y>=detailsTop;detailsTouchY=event.y;detailsTouchScroll=detailsScroll;lastOverviewTap=if(detailsGesture)null else lastOverviewTap}
   if(detailsGesture){
    if(event.action==MotionEvent.ACTION_MOVE){detailsScroll=(detailsTouchScroll+detailsTouchY-event.y).coerceIn(0f,detailsMaxScroll);invalidate()}
    if(event.action==MotionEvent.ACTION_UP||event.action==MotionEvent.ACTION_CANCEL){detailsGesture=false;performClick()}
    return true
   }
   if(event.action==MotionEvent.ACTION_UP){overviewHits.firstOrNull{it.rect.contains(event.x,event.y)}?.let{hit->val again=lastOverviewTap==(hit.date to hit.at);lastOverviewTap=hit.date to hit.at;go(hit.date);timed=hit.at!=null;hit.at?.let{minute=it};if(again)showView("day")};performClick()};return true}
  if(event.action==MotionEvent.ACTION_DOWN){touchY=event.y;touchColumn=if(event.x<width/2f)0 else 1;touchScroll=dayScroll[touchColumn];dragged=false;return true}
  if(dayView&&event.action==MotionEvent.ACTION_MOVE){if(kotlin.math.abs(event.y-touchY)>ViewConfiguration.get(context).scaledTouchSlop)dragged=true;if(dragged){dayAutoScroll=false;dayScroll[touchColumn]=(touchScroll+touchY-event.y).coerceIn(0f,dayMaxScroll[touchColumn]);invalidate()};return true}
  if(event.action==MotionEvent.ACTION_UP){
   if(dayView){if(!dragged)dayHits.firstOrNull{it.rect.contains(event.x,event.y)}?.let{hit->val again=hit.index!=null&&selectedEntry==hit.index;select(date,hit.index);if(hit.index==null){timed=hit.at!=null;hit.at?.let{minute=it}};if(again)editSelected()}}
   else hits.firstOrNull{it.first.contains(event.x,event.y)}?.let{val(d,index)=it.second;val again=date==d&&index!=null&&selectedEntry==index;select(d,index);if(again)editSelected()}
   performClick();return true
  }
  return true
 }
 override fun performClick():Boolean{super.performClick();return true}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas);hits.clear();dayHits.clear();if(overview){drawOverview(canvas);return};if(dayView){drawDay(canvas);return}
  val gap=dp(12f);val pageWidth=(width-gap)/2;val rowHeight=height/4f;val start=date.minusDays((date.dayOfWeek.value-1).toLong())
  paint.color=ink;paint.strokeWidth=dp(1f);paint.style=Paint.Style.STROKE
  canvas.drawRect(.5f,.5f,width-.5f,height-.5f,paint)
  canvas.drawLine(pageWidth,0f,pageWidth,height.toFloat(),paint);canvas.drawLine(pageWidth+gap,0f,pageWidth+gap,height.toFloat(),paint)
  paint.style=Paint.Style.FILL;paint.textSize=dp(19f);paint.typeface=Typeface.DEFAULT
  canvas.drawText(start.format(monthFormat).replaceFirstChar{it.titlecase(locale)},dp(8f),dp(26f),paint)
  if(calendarFilter.suffix().isNotEmpty()){paint.textSize=dp(11f);canvas.drawText(calendarFilter.label().take(40),dp(8f),dp(43f),paint)}
  paint.textSize=dp(11f);canvas.drawText(Ui.format("Week %1\$d",start.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())),dp(8f),rowHeight-dp(8f),paint)
  for(n in 0..6){
   val d=start.plusDays(n.toLong());val right=n>=3;val slot=if(right)n-3 else n+1
   val x=if(right)pageWidth+gap else 0f;val top=slot*rowHeight;val bottom=top+rowHeight
   val labelWidth=dp(44f);val left=if(right)x+dp(6f) else x+labelWidth+dp(5f);val edge=if(right)x+pageWidth-labelWidth-dp(5f) else x+pageWidth-dp(5f)
   val labelX=if(right)x+pageWidth-labelWidth else x
   paint.color=if(d==date)UiStyle.current().selection else UiStyle.current().surface;canvas.drawRect(labelX,top,labelX+labelWidth,bottom,paint)
   val today=d==LocalDate.now()
   if(today&&d!=date){paint.color=UiStyle.current().selection;canvas.drawRect(labelX,top,labelX+labelWidth,top+dp(4f),paint)}
   paint.color=ink;paint.textSize=dp(14f);paint.typeface=Typeface.DEFAULT
   canvas.drawText(d.format(dayFormat),labelX+dp(4f),top+dp(23f),paint);paint.typeface=if(today)Typeface.DEFAULT_BOLD else Typeface.DEFAULT;canvas.drawText(d.dayOfMonth.toString(),labelX+dp(4f),top+dp(41f),paint)
   if(today){paint.textSize=dp(8f);canvas.drawText(Ui.text("Vandaag"),labelX+dp(2f),bottom-dp(6f),paint)}
   paint.typeface=Typeface.DEFAULT;paint.strokeWidth=dp(1f);canvas.drawLine(x+dp(4f),top,x+pageWidth-dp(4f),top,paint)
   val list=items(d);val capacity=((rowHeight-dp(7f))/dp(23f)).toInt().coerceAtLeast(1)
   var offset=0
   if(d==date){val cursor=selectedEntry?.let{list.indexOf(it)}?.coerceAtLeast(0)?:list.size;if(cursor<firstVisible)firstVisible=cursor;if(cursor>=firstVisible+capacity)firstVisible=cursor-capacity+1;offset=firstVisible.coerceAtMost(list.size)}
   canvas.save();canvas.clipRect(left,top+dp(2f),edge,bottom-dp(1f))
   for(row in 0 until capacity){val position=offset+row;val index=list.getOrNull(position);val y=top+dp(5f)+row*dp(23f);val baseline=y+dp(16f)
    if(position>list.size)break
    val selected=d==date&&selectedEntry==index
    if(index==null){
     if(selected){paint.color=ink;canvas.drawRoundRect(left+dp(3f),y+dp(3f),left+dp(9f),y+dp(19f),dp(2f),dp(2f),paint)}
    }else{
     val e=entries.getJSONObject(index);val marker=e.optString("time").ifEmpty{if(e.optBoolean("task")){if(e.optBoolean("done"))"☑" else "☐"}else ""}
     paint.textSize=dp(14f);val markerWidth=paint.measureText(marker)+dp(6f);val markerX=left+BULLET_WIDTH*scale
     if(selected){paint.color=ink;canvas.drawRect(left,y,markerX+markerWidth,y+dp(20f),paint)}
     bullet(canvas,left,y+dp(10f),color(e.optString("calendarKey")),selected)
     paint.color=if(selected)paper else ink;canvas.drawText(marker,markerX+dp(3f),baseline,paint)
     paint.color=ink;val text=calendarTitle(e);val textX=markerX+markerWidth+dp(4f);canvas.drawText(text,textX,baseline,paint)
     if(e.optBoolean("done"))canvas.drawLine(textX,baseline-dp(5f),textX+paint.measureText(text),baseline-dp(5f),paint)
    }
    hits.add(RectF(left,y,edge,y+dp(23f)) to (d to index))
   }
   canvas.restore()
   hits.add(RectF(x,top,x+pageWidth,bottom) to (d to null))
   // Hidden entries above/below the visible rows: "▴ N" top-right, "+N ▾" bottom-right, on every day.
   val(hiddenAbove,hiddenBelow)=AgendaOverflow.week(list.size,offset,capacity)
   if(hiddenAbove>0){val r=pill(canvas,"▴ $hiddenAbove",edge,top+dp(3f));hits.add(0,r to (d to list[offset-1]))}
   if(hiddenBelow>0){val r=pill(canvas,"+$hiddenBelow ▾",edge,bottom-dp(18f));hits.add(0,r to (d to list[offset+capacity]))}
  }
  drawRings(canvas,pageWidth,gap)
  val(above,below)=AgendaOverflow.week(items(date).size,firstVisible,((rowHeight-dp(7f))/dp(23f)).toInt().coerceAtLeast(1))
  contentDescription=Ui.format("Agenda weekboek, %1\$s, %2\$s",Ui.date(date),selectedEntry?.let{entries.getJSONObject(it).optString("title")}?:if(timed)time(minute) else Ui.text("nieuwe hele-dagafspraak"))+(if(above+below>0)", "+Ui.format("%1\$d eerder, %2\$d later",above,below)else "")
 }
 /** Binder rings between the leaves: smaller and in the border colour so they don't fight with entries. */
 private fun drawOverview(canvas:Canvas){
  overviewHits.clear();val fontScale=resources.configuration.fontScale;val header=dp(48f)*fontScale;val footer=dp(80f)*fontScale;val bottom=(height-footer).coerceAtLeast(header+dp(40f));val left=dp(43f);val right=width-dp(5f)
  fun text(value:String,x:Float,y:Float,size:Float=11f){paint.style=Paint.Style.FILL;paint.color=ink;paint.typeface=Typeface.DEFAULT;paint.textSize=dp(size)*fontScale;canvas.drawText(value,x,y,paint)}
  fun rect(r:RectF,c:Int){paint.style=Paint.Style.FILL;paint.color=c;canvas.drawRect(r.left,r.top,r.right,r.bottom,paint)}
  fun outline(r:RectF,c:Int){paint.color=c;paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(1f);canvas.drawRect(r.left,r.top,r.right,r.bottom,paint);paint.style=Paint.Style.FILL}
  val heading=if(viewMode=="year")UiStyle.label("Year planner","Jaarplanner")+" ${date.year}"else UiStyle.label("Busy","Bezetting")+" · "+busyPageStart.format(DateTimeFormatter.ofPattern("d MMM",locale))+" – "+busyPageStart.plusDays(27).format(DateTimeFormatter.ofPattern("d MMM yyyy",locale))
  text(heading+calendarFilter.suffix(),dp(8f),dp(22f),17f)
  if(viewMode=="year"){
   val cw=(right-left)/37;val rh=(bottom-header)/12
   for(col in 0..36)text(java.time.DayOfWeek.of(col%7+1).getDisplayName(java.time.format.TextStyle.NARROW,locale),left+col*cw+dp(2f),header-dp(5f),9f)
   for(month in 1..12){val first=LocalDate.of(date.year,month,1);val y=header+(month-1)*rh;text(first.format(DateTimeFormatter.ofPattern("MMM",locale)),dp(3f),y+rh*.65f)
    for(day in 1..first.lengthOfMonth()){val d=first.withDayOfMonth(day);val x=left+(first.dayOfWeek.value-1+day-1)*cw;val r=RectF(x,y,x+cw,y+rh)
     rect(r,if(d.dayOfWeek.value>=6)UiStyle.current().surface else paper);outline(r,UiStyle.current().border);text(day.toString(),x+dp(1f),y+minOf(rh*.55f,dp(13f)),9f)
     val keys=overviewIndex[d].orEmpty().map{entries.getJSONObject(it.index).optString("calendarKey")}.distinct()
     for((n,key)in keys.take(3).withIndex())rect(RectF(x+dp(1f),r.bottom-dp(3f*(n+1)),r.right-dp(1f),r.bottom-dp(3f*n)),color(key))
     if(keys.size>3)text("+",x+cw-dp(7f),y+dp(10f),8f)
     if(d==LocalDate.now())rect(RectF(x,y,x+cw,y+dp(2f)),ink)
     if(d==date)outline(RectF(x+dp(1f),y+dp(1f),x+cw-dp(1f),y+rh-dp(1f)),ink)
     overviewHits+=OverviewHit(r,d,null)
    }
   }
  }else{
   val start=busyPageStart;val cw=(right-left)/28;val top=header+dp(18f);val hourHeight=(bottom-top)/(busyEnd-busyStart)
   fun y(m:Int)=top+(m/60f-busyStart)*hourHeight
   for(h in busyStart..busyEnd){val yy=y(h*60);text("%02d".format(h),dp(10f),yy,9f);paint.color=UiStyle.current().border;canvas.drawLine(left,yy,right,yy,paint)}
   for(col in 0..27){val d=start.plusDays(col.toLong());val x=left+col*cw;val spans=overviewIndex[d].orEmpty().filter{showDone||!entries.getJSONObject(it.index).optBoolean("done")}
    rect(RectF(x,top,x+cw,bottom),if(d.dayOfWeek.value>=6)UiStyle.current().surface else paper)
    val workLo=maxOf(busyStart,workStart);val workHi=minOf(busyEnd,workEnd);if(workHi>workLo&&d.dayOfWeek.value<6)rect(RectF(x,y(workLo*60),x+cw,y(workHi*60)),UiStyle.current().selection)
    for(h in busyStart..busyEnd){paint.color=UiStyle.current().border;canvas.drawLine(x,y(h*60),x+cw,y(h*60),paint)}
    text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW,locale),x+dp(1f),header-dp(14f),8f);text(d.dayOfMonth.toString(),x+dp(1f),header-dp(3f),9f)
    val untimed=spans.filter{it.untimed};for((n,span)in untimed.take(3).withIndex())rect(RectF(x+dp(1f),header+dp(2f+n*4f),x+cw-dp(1f),header+dp(5f+n*4f)),color(entries.getJSONObject(span.index).optString("calendarKey")))
    val booked=spans.filter{!it.untimed&&it.until>busyStart*60&&it.from<busyEnd*60}.sortedBy{it.from}
    val laneEnds=mutableListOf<Int>();val assigned=booked.map{span->var lane=laneEnds.indexOfFirst{it<=span.from};if(lane<0){lane=laneEnds.size;laneEnds.add(span.until)}else laneEnds[lane]=span.until;span to lane}
    val capacity=((cw-dp(2f))/dp(2f)).toInt().coerceAtLeast(1);val lanes=minOf(laneEnds.size.coerceAtLeast(1),capacity);val lw=(cw-dp(2f))/lanes
    for((span,lane)in assigned){if(lane>=capacity)continue;val e=entries.getJSONObject(span.index);val r=RectF(x+dp(1f)+lane*lw,y(maxOf(span.from,busyStart*60)),x+dp(1f)+(lane+1)*lw,y(minOf(span.until,busyEnd*60)));rect(r,color(e.optString("calendarKey")));if(e.optBoolean("done")){paint.color=ink;canvas.drawLine(r.left,r.top,r.right,r.bottom,paint)}}
    if(laneEnds.size>capacity||untimed.size>3)text("+",x,top+dp(10f),9f)
    if(spans.any{!it.untimed&&it.from<busyStart*60})text("▴",x,top+dp(8f),8f)
    if(spans.any{!it.untimed&&it.until>busyEnd*60})text("▾",x,bottom-dp(2f),8f)
    outline(RectF(x,header,x+cw,bottom),if(d==date)ink else UiStyle.current().border)
    if(d==LocalDate.now())rect(RectF(x,header-dp(16f),x+cw,header-dp(14f)),ink)
    overviewHits+=OverviewHit(RectF(x,header,x+cw,top),d,null)
    for(m in busyStart*60 until busyEnd*60 step 30)overviewHits+=OverviewHit(RectF(x,y(m),x+cw,y(m+30)),d,m)
    if(d==date&&timed&&minute in busyStart*60 until busyEnd*60)outline(RectF(x,y(minute),x+cw,y(minOf(minute+30,busyEnd*60))),ink)
   }
  }
  val list=overviewIndex[date].orEmpty().distinctBy{it.index}.sortedBy{entries.getJSONObject(it.index).optString("time")}.filter{viewMode!="busy"||showDone||!entries.getJSONObject(it.index).optBoolean("done")}
  detailsTop=bottom
  if(detailsDate!=date){detailsDate=date;detailsScroll=0f}
  val line=dp(18f)*fontScale;val noteHeight=if(calendarSources.length()>0)dp(16f)*fontScale else 0f
  val detailBottom=height-noteHeight;val available=(detailBottom-bottom-dp(4f)).coerceAtLeast(1f)
  if(!overviewLoading){detailsMaxScroll=(((list.size+1)/2)*line-available).coerceAtLeast(0f);detailsScroll=detailsScroll.coerceIn(0f,detailsMaxScroll)}
  val columnWidth=width/2f
  for(column in 0..1){
   val x=column*columnWidth;val saved=canvas.save();canvas.clipRect(x,bottom,x+columnWidth-dp(5f),detailBottom)
   for(row in 0 until (list.size+1)/2){val span=list.getOrNull(row*2+column)?:continue;val y=bottom+dp(3f)+row*line-detailsScroll;if(y+line<bottom||y>detailBottom)continue
    val e=entries.getJSONObject(span.index);bullet(canvas,x+dp(3f),y+line/2f,color(e.optString("calendarKey")),false)
    text(((if(e.optBoolean("done"))"✓ "else "")+e.optString("time")+" "+calendarTitle(e)).trim(),x+dp(13f),y+dp(13f)*fontScale)
   };canvas.restoreToCount(saved)
  }
  if(detailsMaxScroll>0){val thumb=(available*available/(available+detailsMaxScroll)).coerceAtLeast(dp(10f));val y=bottom+(available-thumb)*detailsScroll/detailsMaxScroll;rect(RectF(width-dp(3f),y,width-dp(1f),y+thumb),UiStyle.current().muted)}
  if(noteHeight>0)text(UiStyle.label("Synced entries only","Alleen gesynchroniseerde vermeldingen"),dp(6f),height-dp(4f),9f)
  contentDescription=heading+", "+Ui.date(date)+", "+list.size+UiStyle.label(" entries"," vermeldingen")
 }

 private fun drawRings(canvas:Canvas,pageWidth:Float,gap:Float){
  paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(1.6f);paint.color=UiStyle.current().border
  for(y in floatArrayOf(height*.21f,height*.26f,height*.71f,height*.76f))canvas.drawRoundRect(pageWidth-dp(3.2f),y,pageWidth+gap+dp(3.2f),y+dp(5.6f),dp(2.4f),dp(2.4f),paint)
  paint.style=Paint.Style.FILL
 }
 /** A small rounded hint chip, right-aligned at [right]; returns its bounds for hit testing. */
 private fun pill(canvas:Canvas,text:String,right:Float,top:Float):RectF{
  paint.typeface=Typeface.DEFAULT;paint.textSize=dp(10f);val h=dp(15f);val r=RectF(right-paint.measureText(text)-dp(10f),top,right,top+h)
  paint.style=Paint.Style.FILL;paint.color=UiStyle.current().selection;canvas.drawRoundRect(r,h/2,h/2,paint)
  paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(1f);paint.color=ink;canvas.drawRoundRect(r,h/2,h/2,paint)
  paint.style=Paint.Style.FILL;canvas.drawText(text,r.left+dp(5f),r.top+dp(11f),paint);return r
 }
 /** Two leaves with a time gutter. Busy hours expand; each leaf scrolls independently. */
 private fun drawDay(canvas:Canvas){
  if(timed){val h=minute/60;if(h<dayStartHour)dayStartHour=h;if(h>dayStartHour+16)dayStartHour=h-16;dayStartHour=dayStartHour.coerceIn(0,7)}
  val gap=dp(12f);val pageWidth=(width-gap)/2;val base=(height/9f).coerceAtLeast(dp(29f));paint.textSize=dp(14f);paint.typeface=Typeface.DEFAULT;val line=maxOf(dp(23f),paint.fontSpacing+dp(5f))
  if(dayRuleWidth!=pageWidth){dayRuleWidth=pageWidth;dayRulePoints=FloatArray(((pageWidth-dp(14f))/dp(4f)).toInt().coerceAtLeast(0)*2){n->if(n%2==0)dp(5f)+(n/2)*dp(4f)else 0f}}
  val list=items(date);val all=list.filter{parse(entries.getJSONObject(it).optString("time"))==null}
  val byHour=list.filter{parse(entries.getJSONObject(it).optString("time"))!=null}.groupBy{parse(entries.getJSONObject(it).optString("time"))!!/60}
  val outside=AgendaOverflow.day(list.mapNotNull{index->parse(entries.getJSONObject(index).optString("time"))?.let{index to it}},dayStartHour)
  data class Row(val hour:Int,val y:Float,val size:Float,val indices:List<Int>,val insertion:Boolean,val slots:List<Int>,val cursorSlot:Int)
  val columns=(0..1).map{column->
   var y=0f
   (if(column==0)dayStartHour until dayStartHour+8 else dayStartHour+8..dayStartHour+16).map{hour->
    val indices=(if(column==0&&hour==dayStartHour)all else emptyList())+(byHour[hour]?:emptyList())
    val insertion=selectedEntry==null&&((timed&&minute/60==hour)||(!timed&&column==0&&hour==dayStartHour))
    var previous=-1;val capacity=((base-dp(4f))/line).toInt().coerceAtLeast(1)
    val ordered=indices.map{it as Int?}.toMutableList();if(insertion)ordered.add(null)
    ordered.sortWith(compareBy<Int?>({index->if(index==null){if(timed)minute else -1}else parse(entries.getJSONObject(index).optString("time"))?:-1},{it==null}))
    val positions=mutableMapOf<Int?,Int>()
    for(index in ordered){val at=if(index==null){if(timed)minute else null}else parse(entries.getJSONObject(index).optString("time"));val desired=if(at==null)previous+1 else kotlin.math.round((at%60)/60f*capacity).toInt().coerceIn(0,capacity-1);previous=maxOf(desired,previous+1);positions[index]=previous}
    val slots=indices.map{positions.getValue(it)};val cursorSlot=positions[null]?:0
    val size=maxOf(base,((if(insertion)maxOf(previous,cursorSlot)else previous)+1).coerceAtLeast(1)*line+dp(4f))
    Row(hour,y,size,indices,insertion,slots,cursorSlot).also{y+=size}
   }.let{rows->
    // Fit the leaf: a busy hour grows, so quiet hours give up height (down to one line) instead of clipping the last row.
    val available=(height-(if(column==0)base else 0f)).coerceAtLeast(1f);val total=rows.sumOf{it.size.toDouble()}.toFloat()
    fun floor(r:Row)=((if(r.slots.isEmpty()&&!r.insertion)0 else (r.slots+r.cursorSlot).maxOrNull()?:0)+1)*line+dp(4f)
    val slack=rows.sumOf{(it.size-floor(it)).coerceAtLeast(0f).toDouble()}.toFloat()
    if(total<=available||slack<=0f)rows else{val ratio=minOf(1f,(total-available)/slack);var top=0f
     rows.map{r->val size=r.size-(r.size-floor(r)).coerceAtLeast(0f)*ratio;r.copy(y=top,size=size).also{top+=size}}}
   }
  }
  for(column in 0..1){
   val x=if(column==0)0f else pageWidth+gap;val top=if(column==0)base else 0f;val available=(height-top).coerceAtLeast(1f);val rows=columns[column]
   dayMaxScroll[column]=(rows.sumOf{it.size.toDouble()}.toFloat()-available).coerceAtLeast(0f)
   dayScroll[column]=dayScroll[column].coerceIn(0f,dayMaxScroll[column])
   if(dayAutoScroll){rows.firstOrNull{selectedEntry?.let{e->e in it.indices}?:it.insertion}?.let{row->
    val position=selectedEntry?.let{row.slots[row.indices.indexOf(it)]}?:row.cursorSlot
    val y=row.y+dp(3f)+position*line
    if(y<dayScroll[column])dayScroll[column]=y
    if(y+line>dayScroll[column]+available)dayScroll[column]=y+line-available
    dayScroll[column]=dayScroll[column].coerceIn(0f,dayMaxScroll[column])
   }}
   val saved=canvas.save();canvas.clipRect(x+dp(1f),top,x+pageWidth-dp(1f),height-dp(1f))
   val left=x+dp(30f);val edge=x+pageWidth-dp(8f)
   for(row in rows){
    val y=top+row.y-dayScroll[column];val bottom=y+row.size;if(bottom<top||y>height)continue
    // Duration bars in the hour gutter, including overlaps and fractional hours.
    for(index in list){val e=entries.getJSONObject(index);val from=parse(e.optString("time"))?:continue;val until=(from+e.optInt("duration",60).coerceAtLeast(0)).coerceAtMost(1440);val lo=maxOf(from,row.hour*60);val hi=minOf(until,(row.hour+1)*60)
     if(hi>lo){paint.color=if(index==selectedEntry)UiStyle.current().accent else color(e.optString("calendarKey"));paint.style=Paint.Style.FILL;canvas.drawRect(x+dp(4f),y+(lo-row.hour*60)/60f*row.size,x+dp(23f),y+(hi-row.hour*60)/60f*row.size,paint)}
    }
    paint.color=UiStyle.current().border;paint.strokeWidth=dp(1f);val ruleSave=canvas.save();canvas.translate(x,bottom);canvas.drawPoints(dayRulePoints,paint);canvas.restoreToCount(ruleSave)
    paint.color=ink;paint.textSize=dp(10f);paint.typeface=Typeface.DEFAULT;canvas.drawText(row.hour.toString(),x+dp(6f),y+dp(14f),paint)
    val rowSave=canvas.save();canvas.clipRect(left,y,edge,bottom)
    for((position,index)in row.indices.withIndex()){
     val e=entries.getJSONObject(index);val entryY=y+dp(3f)+row.slots[position]*line;val baseline=entryY+dp(16f);val selected=index==selectedEntry
     val marker=e.optString("time").ifEmpty{if(e.optBoolean("task")){if(e.optBoolean("done"))"☑" else "☐"}else ""}
     paint.textSize=dp(14f);paint.typeface=Typeface.DEFAULT;val markerWidth=paint.measureText(marker)+dp(6f);val markerX=left+BULLET_WIDTH*scale
     if(selected){paint.color=ink;canvas.drawRect(left,entryY,markerX+markerWidth,entryY+dp(20f),paint)}
     bullet(canvas,left,entryY+dp(10f),color(e.optString("calendarKey")),selected)
     paint.color=if(selected)paper else ink;canvas.drawText(marker,markerX+dp(3f),baseline,paint)
     paint.color=ink;val title=calendarTitle(e);val textX=markerX+markerWidth+dp(4f);canvas.drawText(title,textX,baseline,paint)
     if(e.optBoolean("done"))canvas.drawLine(textX,baseline-dp(5f),textX+paint.measureText(title),baseline-dp(5f),paint)
     val rect=RectF(left,maxOf(top,entryY),edge,minOf(height.toFloat(),entryY+line));if(rect.height()>0)dayHits.add(DayHit(rect,index,parse(e.optString("time"))))
    }
    if(row.insertion){val yCursor=y+dp(6f)+row.cursorSlot*line;paint.color=ink;canvas.drawRoundRect(left+dp(3f),yCursor,left+dp(9f),yCursor+dp(16f),dp(2f),dp(2f),paint)}
    canvas.restoreToCount(rowSave)
    val rect=RectF(x,maxOf(top,y),x+pageWidth,minOf(height.toFloat(),bottom));if(rect.height()>0)dayHits.add(DayHit(rect,null,row.hour*60))
   }
   canvas.restoreToCount(saved)
   // Entries scrolled out of this leaf, plus (right leaf) entries after the hour window.
   var above=0;var below=0;for(row in rows)for(slot in row.slots){val entryY=row.y+dp(3f)+slot*line;if(entryY+dp(20f)<=dayScroll[column])above++ else if(entryY>=dayScroll[column]+available)below++}
   var footerRight=edge
   if(column==1&&outside.second.isNotEmpty()){val first=outside.second.first();val r=pill(canvas,Ui.format("▾ %1\$d later (%2\$s)",outside.second.size,time(first.second)),footerRight,height-dp(18f));dayHits.add(0,DayHit(r,first.first,first.second));footerRight=r.left-dp(4f)}
   if(dayMaxScroll[column]>0){
    if(dayScroll[column]>0){if(above>0)pill(canvas,"▴ $above",edge,top+dp(3f))else{paint.color=ink;paint.textSize=dp(10f);canvas.drawText("▴",edge,top+dp(11f),paint)}}
    if(dayScroll[column]<dayMaxScroll[column]){if(below>0)pill(canvas,"▾ $below",footerRight,height-dp(18f))else{paint.color=ink;paint.textSize=dp(10f);canvas.drawText("▾",footerRight,height-dp(3f),paint)}}
   }
  }
  // Date title occupies the upper-left row, as in the original day book.
  paint.color=paper;paint.style=Paint.Style.FILL;canvas.drawRect(0f,0f,pageWidth,base,paint)
  val today=date==LocalDate.now();val earlierText=outside.first.firstOrNull()?.let{Ui.format("▴ %1\$d eerder (%2\$s)",outside.first.size,time(it.second))}
  paint.color=ink;paint.typeface=Typeface.DEFAULT;paint.textSize=dp(10f);val todayWidth=if(today)paint.measureText(Ui.text("Vandaag"))+dp(20f)else 0f;val earlierWidth=earlierText?.let{paint.measureText(it)+dp(14f)}?:0f
  val heading=date.format(DateTimeFormatter.ofPattern("EEE d LLL yyyy",locale))+calendarFilter.suffix();paint.typeface=if(today)Typeface.DEFAULT_BOLD else Typeface.DEFAULT;paint.textSize=dp(19f);val headingWidth=(pageWidth-dp(16f)-todayWidth-earlierWidth).coerceAtLeast(dp(30f));paint.textSize=(dp(19f)*minOf(1f,headingWidth/paint.measureText(heading))).coerceAtLeast(dp(10f))
  val headingSave=canvas.save();canvas.clipRect(dp(2f),0f,pageWidth-dp(2f),base);canvas.drawText(heading,dp(8f),base*.66f,paint);canvas.restoreToCount(headingSave);paint.typeface=Typeface.DEFAULT
  if(today){paint.textSize=dp(10f);val text=Ui.text("Vandaag");val w=paint.measureText(text)+dp(8f);paint.color=ink;canvas.drawRect(pageWidth-w-dp(7f),dp(2f),pageWidth-dp(7f),dp(18f),paint);paint.color=paper;canvas.drawText(text,pageWidth-w-dp(3f),dp(14f),paint)}
  if(earlierText!=null){val first=outside.first.first();val r=pill(canvas,earlierText,pageWidth-dp(7f)-(if(today)todayWidth-dp(8f)else 0f),dp(3f));dayHits.add(0,DayHit(r,first.first,first.second))}
  dayHits.add(DayHit(RectF(0f,0f,pageWidth,base),null,null))
  paint.color=ink;paint.strokeWidth=dp(1f);canvas.drawLine(dp(7f),base-dp(1f),pageWidth-dp(7f),base-dp(1f),paint)
  paint.color=ink;paint.style=Paint.Style.STROKE;canvas.drawRect(.5f,.5f,width-.5f,height-.5f,paint);canvas.drawLine(pageWidth,0f,pageWidth,height.toFloat(),paint);canvas.drawLine(pageWidth+gap,0f,pageWidth+gap,height.toFloat(),paint)
  drawRings(canvas,pageWidth,gap);dayAutoScroll=false
  contentDescription=Ui.format("Agenda dagboek, %1\$s, %2\$s",Ui.date(date),selectedEntry?.let{entries.getJSONObject(it).optString("title")}?:if(timed)time(minute) else Ui.text("Hele dag"))+(if(outside.first.size+outside.second.size>0)", "+Ui.format("%1\$d eerder, %2\$d later",outside.first.size,outside.second.size)else "")
 }
 private fun calendarSource(id:String):JSONObject?=(0 until calendarSources.length()).map{calendarSources.getJSONObject(it)}.firstOrNull{it.optString("sourceId")==id}
 private fun canWrite(ext:JSONObject)=calendarSource(ext.optString("sourceId"))?.optBoolean("canWrite")==true&&ext.optString("version").isNotEmpty()
 private fun statusLabel(status:String)=Ui.text(when(status){"pending"->"Wacht op sync";"sending"->"Wordt verstuurd";"accepted"->"Wacht op bevestiging";"confirmed"->"Bevestigd";"uncertain"->"Uitkomst onzeker";"conflict"->"Conflict";"rejected"->"Niet uitgevoerd";else->status})
 private fun entryTitle(e:JSONObject)=e.optString("title")+if(e.has("calendarCommand"))" · "+(if(e.optString("commandAction")=="delete")Ui.text("Verwijderen")+" · " else "")+statusLabel(e.optString("commandStatus"))else ""
 private fun submit(payload:JSONObject,identity:String){engine.call(JSONObject().put("op","office_calendar_submit").put("id",identity).put("payload",payload),{value->reload((value as JSONObject).getString("id"))},{host.error(it)})}
 fun showCommands(){engine.call(JSONObject().put("op","office_calendar_view").put("includeOffline",allCalendars),{value->calendarCommands=(value as JSONObject).getJSONArray("commands");val list=(0 until calendarCommands.length()).map{calendarCommands.getJSONObject(it)}.filter{it.getJSONObject("payload").optString("status")!="confirmed"&&!it.optBoolean("resolved")};if(list.isEmpty()){EpocDialogBuilder(context).titleUi("Agenda-opdrachten").messageUi("Geen wachtende opdrachten of meldingen.").positiveUi("OK",null).showUi()}else EpocDialogBuilder(context).titleUi("Agenda-opdrachten").itemsUi({list.map{val p=it.getJSONObject("payload");(p.optJSONObject("event")?.optString("title")?:p.optJSONObject("changes")?.optString("title")?:p.optString("action"))+" · "+statusLabel(p.optString("status"))}.toTypedArray()}){_,n->showCommand(list[n].getString("id"))}.negativeUi("Sluiten",null).showUi()},{host.error(it)})}
 private fun showCommand(id:String){engine.call(JSONObject().put("op","office_calendar_view").put("includeOffline",allCalendars),{value->calendarCommands=(value as JSONObject).getJSONArray("commands");presentCommand(id)},{host.error(it)})}
 private fun presentCommand(id:String){val cmd=(0 until calendarCommands.length()).map{calendarCommands.getJSONObject(it)}.firstOrNull{it.optString("id")==id}?:return;val p=cmd.getJSONObject("payload");val status=p.optString("status");val outcome=p.optJSONObject("outcome");val message={buildString{append(statusLabel(status));append("\n");append(calendarSource(p.optString("sourceId"))?.optString("label")?:p.optString("sourceId"));
   if(status=="uncertain"){append("\n\n");append(Ui.text("Controleer de oorspronkelijke agenda. Deze opdracht wordt niet automatisch opnieuw verstuurd."))}
   if(status=="conflict"){append("\n\n");append(Ui.text("De afspraak is intussen gewijzigd. Bekijk de huidige afspraak voordat je opnieuw bewerkt."))}
   if(status=="rejected"){append("\n\n");append(Ui.text("De wijziging is niet uitgevoerd. Controleer de kalender en schrijfrechten."))}
   append("\n\n");append(Ui.text("Jouw wijziging:"));append("\n");append(describeEvent(p.optJSONObject("event")?:p.optJSONObject("changes"),p.optString("sourceId"),p.optString("action")))
   outcome?.optJSONObject("remote")?.let{append("\n\n");append(Ui.text("Huidige afspraak:"));append("\n");append(describeEvent(it,p.optString("sourceId"),""))}
  }}
  val builder=EpocDialogBuilder(context).titleUi("Agenda-opdracht").messageUi(message).negativeUi("Sluiten",null)
  if(status in listOf("conflict","rejected")&&!cmd.optBoolean("resolved"))builder.positiveUi("Opnieuw bewerken"){_,_->reviewCommand(id,p)}
  builder.showUi()
 }
 private fun describeEvent(event:JSONObject?,source:String,action:String):String{
  if(action=="delete")return Ui.text("Afspraak verwijderen")
  if(event==null)return Ui.text("Geen velden gewijzigd")
  fun at(value:JSONObject):String{if(value.has("date"))return Ui.format("%1\$s (hele dag)",try{Ui.date(LocalDate.parse(value.optString("date")))}catch(_:Exception){value.optString("date")});return try{java.time.OffsetDateTime.parse(value.getString("dateTime")).atZoneSameInstant(java.time.ZoneId.of(calendarSource(source)?.optString("timezone")?.takeIf{it.isNotBlank()&&it!="null"}?:"Europe/Amsterdam")).format(DateTimeFormatter.ofPattern("d MMM uuuu HH:mm",locale))}catch(e:Exception){Ui.text("Tijdstip niet beschikbaar")}}
  return buildList<String>{if(event.has("title"))add(event.optString("title"));event.optJSONObject("start")?.let{add(Ui.format("Begin: %1\$s",at(it)))};event.optJSONObject("end")?.let{add(Ui.format("Einde: %1\$s",at(it)))};event.optString("location").takeIf{it.isNotEmpty()}?.let{add(Ui.format("Locatie: %1\$s",it))};event.optString("description").takeIf{it.isNotEmpty()}?.let{add(it)}}.joinToString("\n")
 }
 private fun reviewCommand(id:String,p:JSONObject){
  if(calendarSource(p.optString("sourceId"))?.optBoolean("canWrite")!=true){host.error("Schakel eerst schrijfrechten voor deze kalender in.");return}
  if(p.optString("action")=="create"){editForm("",null,JSONObject().put("sourceId",p.getString("sourceId")).put("event",p.getJSONObject("event")).put("resolves",id));return}
  val index=(0 until entries.length()).firstOrNull{entries.getJSONObject(it).optString("id")==p.optString("target")}
  if(index==null){host.error("De oorspronkelijke afspraak is verwijderd. Maak zo nodig een nieuwe afspraak.");return}
  val baseline=JSONObject(entries.getJSONObject(index).toString());for(k in listOf("calendarCommand","commandStatus","commandAction"))baseline.remove(k)
  val remote=p.optJSONObject("outcome")?.optJSONObject("remote");if(remote!=null){applyCanonical(baseline,remote,p.optString("sourceId"));val ext=baseline.getJSONObject("external");ext.put("version",remote.optString("version")).put("start",remote.getJSONObject("start")).put("end",remote.getJSONObject("end"))}
  editForm("",index,JSONObject().put("baseline",baseline).put("changes",p.optJSONObject("changes")?:JSONObject()).put("resolves",id))
 }
 private fun applyCanonical(entry:JSONObject,event:JSONObject,source:String){
  if(event.has("title"))entry.put("title",event.getString("title"))
  val start=event.optJSONObject("start")?:return;val end=event.optJSONObject("end")?:return
  if(start.has("date")){entry.put("date",start.getString("date")).remove("time");entry.remove("duration")}else{val zone=java.time.ZoneId.of(calendarSource(source)?.optString("timezone")?.takeIf{it.isNotBlank()&&it!="null"}?:"Europe/Amsterdam");val instant=java.time.OffsetDateTime.parse(start.getString("dateTime")).toInstant();val local=instant.atZone(zone);entry.put("date",local.toLocalDate().toString()).put("time",local.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT))).put("duration",java.time.Duration.between(instant,java.time.OffsetDateTime.parse(end.getString("dateTime")).toInstant()).toMinutes())}
 }
 private fun calendarTimes(date:LocalDate,time:String,duration:Int,zoneName:String,fold:Int,existing:JSONObject?):Pair<JSONObject,JSONObject>{
  if(time.isEmpty()){val start=existing?.optJSONObject("start")?.optString("date")?.takeIf{it.isNotEmpty()};val end=existing?.optJSONObject("end")?.optString("date")?.takeIf{it.isNotEmpty()};val days=if(start!=null&&end!=null)java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end)).coerceAtLeast(1)else 1;return JSONObject().put("date",date.toString()) to JSONObject().put("date",date.plusDays(days).toString())}
  require(duration>0){"De duur moet groter zijn dan nul"};val zone=java.time.ZoneId.of(zoneName);val local=java.time.LocalDateTime.of(date,java.time.LocalTime.parse(time));val offsets=zone.rules.getValidOffsets(local);require(offsets.isNotEmpty()){"Dit tijdstip bestaat niet door de overgang naar zomertijd"};val start=java.time.ZonedDateTime.ofLocal(local,zone,offsets[fold.coerceIn(0,offsets.size-1)]).toInstant();val end=start.plusSeconds(duration*60L);return JSONObject().put("dateTime",start.toString()).put("timeZone",zone.id) to JSONObject().put("dateTime",end.toString()).put("timeZone",zone.id)
 }
 fun edit(seed:String="",index:Int?=null){editForm(seed,index,null)}
 private fun editForm(seed:String,index:Int?,review:JSONObject?){
  if(!loaded)return
  if(index==null&&requestedDocument==null&&(0 until calendarSources.length()).none{calendarSources.getJSONObject(it).optBoolean("canWrite")}){host.error(UiStyle.label("Choose a writable synced calendar or create an offline calendar.","Kies een schrijfbare gekoppelde kalender of maak een offline kalender."));return}
  val selected=index?.let{JSONObject(entries.getJSONObject(it).toString())}
  if(selected?.has("calendarCommand")==true&&review==null){showCommand(selected.getString("calendarCommand"));return}
  val original=review?.optJSONObject("baseline")?.let{JSONObject(it.toString())}?:selected
  val offlineTarget=original?.optLong("offlineDocumentId")?.takeIf{original.has("offlineDocumentId")}?:requestedDocument
  val ext=original?.optJSONObject("external")
  if(ext!=null&&!canWrite(ext)){EpocDialogBuilder(context).titleUi("Geïmporteerde afspraak").messageUi{original.optString("title")+"\n"+try{Ui.date(LocalDate.parse(original.optString("date")))}catch(_:Exception){original.optString("date")}+" "+original.optString("time")+"\n"+Ui.format("%1\$d min.",original.optInt("duration"))+"\n\n"+Ui.text("Deze kalender is alleen-lezen. Doorstrepen/herstellen kan met Spatie.")}.positiveUi("OK",null).showUi();return}
  val baseline=original?.let{JSONObject(it.toString())};val display=original?.let{JSONObject(it.toString())}?:JSONObject()
  val reviewEvent=review?.optJSONObject("event")?:review?.optJSONObject("changes");if(reviewEvent!=null){val complete=JSONObject().put("title",display.optString("title")).put("start",ext?.optJSONObject("start")).put("end",ext?.optJSONObject("end"));val keys=reviewEvent.keys();while(keys.hasNext()){val key=keys.next();complete.put(key,reviewEvent.get(key))};applyCanonical(display,complete,ext?.optString("sourceId")?:review!!.optString("sourceId"))}
  editingPopup=true
  val a=host.activity;val dialog=Dialog(a);PopupRegistry.install(dialog);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
  fun border()=GradientDrawable().apply{setColor(paper);setStroke(dp(1f).toInt().coerceAtLeast(1),ink)}
  val panel=LinearLayout(a).apply{orientation=1;background=border();setPadding(dp(3f).toInt(),dp(3f).toInt(),dp(3f).toInt(),dp(3f).toInt())}
  panel.addView(TextView(a).apply{textUi{Ui.format(if(index==null)"Nieuwe dagafspraak — %1\$s" else "Dagafspraak bewerken — %1\$s",Ui.date(date))};textSize=17f;setTextColor(ink);setBackgroundColor(UiStyle.current().selection);setPadding(12,6,12,6)})
  val body=LinearLayout(a);val form=LinearLayout(a).apply{orientation=1}
  val formScroll=object:ScrollView(a){override fun onMeasure(w:Int,h:Int){super.onMeasure(w,MeasureSpec.makeMeasureSpec((resources.displayMetrics.heightPixels-dp(100f).toInt()).coerceAtLeast(dp(150f).toInt()),MeasureSpec.AT_MOST))}}.apply{addView(form)};body.addView(formScroll,LinearLayout.LayoutParams(0,-2,1f))
  fun field(value:String,description:String)=EditText(a).apply{setSingleLine(true);inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;setText(value);textSize=16f;descriptionUi(description);setTextColor(ink);setSelectAllOnFocus(true);setPadding(6,0,6,0);minHeight=dp(32f).toInt()}
  fun row(label:String,view:View){val r=LinearLayout(a).apply{gravity=Gravity.CENTER_VERTICAL};r.addView(TextView(a).apply{textUi(label);textSize=16f;setTextColor(ink)},LinearLayout.LayoutParams(dp(140f).toInt(),dp(34f).toInt()));r.addView(view,LinearLayout.LayoutParams(0,dp(34f).toInt(),1f));form.addView(r)}
  val text=field(display.optString("title",seed),"Afspraaktekst");text.setSelectAllOnFocus(false)
  val useTime=CheckBox(a).apply{isChecked=if(display.has("date"))display.optString("time").isNotEmpty()else timed;descriptionUi("Met tijdstip")}
  val startMinute=parse(display.optString("time"))?:minute;val duration=display.optInt("duration",60)
  val start=field(time(startMinute),"Begintijd");val length=field(time(duration.coerceIn(0,1439)),"Duur");val end=field(time((startMinute+duration)%1440),"Eindtijd")
  val task=CheckBox(a).apply{isChecked=display.optBoolean("task");descriptionUi("Taak")}
  var eventDate=display.optString("date").takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)}?:date
  var updateFold:()->Unit={}
  val dateButton=Button(a).apply{textUi{Ui.date(eventDate)};textSize=16f;isAllCaps=false;minHeight=0;minimumHeight=0;setPadding(4,0,4,0);setOnClickListener{DateChooser.show(a,eventDate){eventDate=it;Ui.refreshView(this);updateFold()}}}
  val destinations=if(offlineTarget!=null)listOf<JSONObject?>(null)else (0 until calendarSources.length()).map{calendarSources.getJSONObject(it)}.filter{it.optBoolean("canWrite")}
  val calendar=Spinner(a).apply{descriptionUi("Kalender");choicesUi({destinations.map{it?.optString("label")?:Ui.text("Alleen deze server")}.toTypedArray()})}
  val preferred=if(offlineTarget!=null)""else review?.optString("sourceId")?:preferences.getString("destination","").orEmpty();if(preferred.isNotEmpty())calendar.setSelection(destinations.indexOfFirst{it?.optString("sourceId")==preferred})
  if(ext!=null)row("Kalender",TextView(a).apply{textUi{calendarSource(ext.optString("sourceId"))?.optString("label")?:Ui.text("Gekoppelde agenda")}})else if(index==null&&destinations.isNotEmpty())row("Kalender",calendar)
  row("Datum",dateButton);row("Tekst",text);row("Met tijdstip",useTime);row("Begintijd",start);row("Duur",length);row("Eindtijd",end);row("Taak",task)
  val fold=Spinner(a).apply{descriptionUi("Dubbele tijd bij wintertijd");choicesUi(arrayOf("Eerste voorkomen","Tweede voorkomen"))};row("Wintertijd",fold);val foldRow=form.getChildAt(form.childCount-1);foldRow.visibility=GONE
  val buttons=LinearLayout(a).apply{orientation=1;setPadding(dp(12f).toInt(),0,0,0)}
  val cancel=Button(a).apply{Ui.bind(this,"Annuleren (Esc)");isAllCaps=false;textSize=12f;setSingleLine(false);maxLines=2;minWidth=0;minimumWidth=0;setPadding(4,0,4,0);setOnClickListener{dialog.dismiss()}}
  val ok=Button(a).apply{Ui.bind(this,"OK (Ctrl+Enter)");isAllCaps=false;textSize=12f;maxLines=2;minWidth=0;minimumWidth=0;setPadding(4,0,4,0)};buttons.addView(cancel);buttons.addView(ok);body.addView(buttons,LinearLayout.LayoutParams(dp(105f).toInt(),-2));panel.addView(body)
  var updating=false
  fun watch(view:EditText,action:()->Unit){view.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,st:Int,c:Int,af:Int){};override fun onTextChanged(s:CharSequence?,st:Int,b:Int,c:Int){if(!updating){updating=true;action();updating=false}};override fun afterTextChanged(e:Editable?){} })}
  fun selectedSource()=ext?.optString("sourceId")?:destinations.getOrNull(calendar.selectedItemPosition)?.optString("sourceId")
  updateFold={val source=selectedSource();val zone=java.time.ZoneId.of(calendarSource(source?:"")?.optString("timezone")?.takeIf{it.isNotBlank()&&it!="null"}?:"Europe/Amsterdam");val at=parse(start.text.toString());foldRow.visibility=if(source!=null&&useTime.isChecked&&at!=null&&zone.rules.getValidOffsets(java.time.LocalDateTime.of(eventDate,java.time.LocalTime.of(at/60,at%60))).size>1)VISIBLE else GONE}
  if(ext?.optJSONObject("start")?.has("dateTime")==true){val instant=java.time.OffsetDateTime.parse(ext.getJSONObject("start").getString("dateTime")).toInstant();val zone=java.time.ZoneId.of(calendarSource(ext.optString("sourceId"))?.optString("timezone")?.takeIf{it.isNotBlank()&&it!="null"}?:"Europe/Amsterdam");val local=instant.atZone(zone);val offsets=zone.rules.getValidOffsets(local.toLocalDateTime());fold.setSelection(offsets.indexOf(local.offset).coerceAtLeast(0))}
  fun updateEnd(){val s=parse(start.text.toString());val l=parse(length.text.toString());if(s!=null&&l!=null)end.setText(time((s+l)%1440));updateFold()}
  watch(start){updateEnd()};watch(length){updateEnd()};watch(end){val s=parse(start.text.toString());val e=parse(end.text.toString());if(s!=null&&e!=null)length.setText(time((e-s+1440)%1440))}
  fun enableTime(){for(v in listOf(start,length,end)){v.isEnabled=useTime.isChecked;v.alpha=if(useTime.isChecked)1f else .35f};updateFold()}
  useTime.setOnCheckedChangeListener{_,_->enableTime()};enableTime()
  calendar.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){task.isEnabled=selectedSource()==null;if(!task.isEnabled)task.isChecked=false;updateFold()}};if(ext!=null){task.isEnabled=false;task.isChecked=false}
  var saving=false;val identity=java.util.UUID.randomUUID().toString()
  fun save(){
   if(saving)return
   if(text.text.isBlank()){text.errorUi("Vul een tekst in");text.requestFocus();return}
   val s=parse(start.text.toString());val l=parse(length.text.toString())
   if(useTime.isChecked&&(s==null||l==null||l==0)){(if(s==null)start else length).apply{errorUi("Gebruik uu:mm; duur groter dan nul");requestFocus()};return}
   val targetSource=selectedSource()
   if(offlineTarget==null&&targetSource.isNullOrEmpty()){host.error(UiStyle.label("Choose a destination calendar.","Kies een doelkalender."));return}
   if(!targetSource.isNullOrEmpty()){
    if(task.isChecked){task.errorUi("Taken blijven lokaal");return};val source=calendarSource(targetSource)?:run{host.error("Kalenderbron is niet meer beschikbaar");return}
    try{
     val changes=JSONObject();if(ext==null||text.text.toString()!=original!!.optString("title"))changes.put("title",text.text.toString());val newTime=if(useTime.isChecked)time(s!!)else ""
     if(ext==null||eventDate.toString()!=original!!.optString("date")||newTime!=original.optString("time")||useTime.isChecked&&l!=original.optInt("duration",60)){val values=calendarTimes(eventDate,newTime,l?:0,source.optString("timezone","Europe/Amsterdam"),fold.selectedItemPosition,ext);changes.put("start",values.first).put("end",values.second)}
     if(changes.length()==0){dialog.dismiss();return}
     val payload=JSONObject().put("sourceId",targetSource).put("action",if(ext==null)"create" else "update");if(review?.has("resolves")==true)payload.put("resolves",review.getString("resolves"));if(ext==null)payload.put("event",changes)else payload.put("target",original!!.getString("id")).put("version",ext.getString("version")).put("changes",changes)
     preferences.edit().putString("destination",targetSource).apply();saving=true;ok.isEnabled=false;engine.call(JSONObject().put("op","office_calendar_submit").put("id",identity).put("payload",payload),{value->date=eventDate;reloadSelection=(value as JSONObject).getString("id");dialog.dismiss()},{message->saving=false;ok.isEnabled=true;host.error(message)})
    }catch(e:Exception){host.error(e.message?:"Ongeldig tijdstip")};return
   }
   val e=original?:JSONObject().put("id",java.util.UUID.randomUUID().toString());e.put("title",text.text.toString()).put("date",eventDate.toString()).put("task",task.isChecked).put("done",original?.optBoolean("done")?:false)
   if(useTime.isChecked)e.put("time",time(s!!)).put("duration",l)else{e.remove("time");e.remove("duration")}
   offlineTarget?.let{e.put("offlineDocumentId",it)}
   if(index==null){entries.put(e);selectedEntry=entries.length()-1}else selectedEntry=index
   date=eventDate;firstVisible=0;dayAutoScroll=true;timed=useTime.isChecked;if(s!=null)minute=s;put(JSONObject(e.toString()),baseline);invalidate();dialog.dismiss()
  }
  ok.setOnClickListener{save()};PopupRegistry.primary(dialog,ok);dialog.setContentView(panel)
  UiStyle.watch(panel,"agenda-editor-theme"){
   panel.background=border();(panel.getChildAt(0) as TextView).setBackgroundColor(UiStyle.current().selection)
   fun colors(v:View){if(v is TextView)v.setTextColor(ink);if(v is ViewGroup)for(n in 0 until v.childCount)colors(v.getChildAt(n))}
   colors(panel);panel.invalidate()
  }

  dialog.setOnKeyListener{_,code,event->if(event.action==KeyEvent.ACTION_DOWN){when{code==KeyEvent.KEYCODE_ESCAPE->{if(!saving)dialog.dismiss();true};code==KeyEvent.KEYCODE_ENTER&&!event.isShiftPressed->{val focus=dialog.currentFocus;when{event.isCtrlPressed->{save();true};focus is Spinner->false;focus is Button->{focus.performClick();true};else->{save();true}}};else->false}}else false}
  dialog.setOnDismissListener{editingPopup=false;reload();requestFocus();invalidate()};dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);dialog.showUi();dialog.window?.setBackgroundDrawableResource(android.R.color.transparent);dialog.window?.setLayout(minOf(dp(660f).toInt(),resources.displayMetrics.widthPixels-dp(24f).toInt()),WindowManager.LayoutParams.WRAP_CONTENT);text.requestFocus();text.setSelection(text.text.length)
 }
}
