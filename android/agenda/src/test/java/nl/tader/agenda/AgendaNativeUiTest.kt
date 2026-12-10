package nl.tader.agenda
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.*
import android.text.Spanned
import android.text.style.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Engine
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
@Implements(value=Engine::class,isInAndroidSdk=false)
class AgendaUiEngineShadow {
 companion object {val calls=mutableListOf<String>();var entries:JSONArray?=null}
 @Implementation fun call(request:JSONObject,done:(Any?)->Unit,fail:(String)->Unit){
  val op=request.optString("op");calls+=op
  val value:Any=when(op){
   "system_list"->JSONArray().put(JSONObject().put("key","folder:test").put("kind","folder").put("name","User folder").put("parent",""))
   "office_agenda_sets"->JSONArray()
   "office_calendar_view"->JSONObject().put("entries",entries?:JSONArray().put(JSONObject().put("id","event").put("title","User event").put("date",java.time.LocalDate.now().toString()).put("time","09:00"))).put("sources",JSONArray().put(JSONObject().put("sourceId","fixture").put("label","Fixture").put("canWrite",true).put("timezone","Europe/Amsterdam"))).put("commands",JSONArray())
   "save"->JSONObject().put("id",request.optLong("id",1)).put("title",request.optString("title"))
   else->JSONObject()
  }
  Handler(Looper.getMainLooper()).post{done(value)}
 }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],shadows=[AgendaUiEngineShadow::class],instrumentedPackages=["nl.tader.bridge"])
class AgendaNativeUiTest {
 private lateinit var activity:EpocActivity
 private lateinit var host:Host
 private class Host(override val activity:EpocActivity):EpocHost {var actions=listOf<EpocCommand>();override fun commands(items:List<EpocCommand>){actions=items};override fun open(app:EpocApp){};override fun activate(name:String){};override fun forgetDocument(id:Long){};override fun commandMenu(){}}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
 private fun get(target:Any,name:String):Any?=target.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(target)
 private fun command(id:String)=host.actions.single{it.id==id}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();host=Host(activity);Ui.setLanguage(activity,"nl");UiStyle.set(activity,"light");AgendaUiEngineShadow.calls.clear();AgendaUiEngineShadow.entries=null;activity.getSharedPreferences("agenda-view",0).edit().clear().commit()}
 @After fun finish(){PopupRegistry.active().reversed().forEach{it.dismiss()};activity.finish();idle();UiStyle.set(activity,"light")}
 @Test fun viewNavigationCalendarsAndRightActionsShareRegisteredCommands(){
  val root=AgendaApp().create(host);idle()
  for(id in listOf("agenda.view","agenda.today","agenda.go-to"))assertSame(command(id),(root as EpocShell).railCommands.single{it.id==id})
  assertEquals(listOf("Weergave"),command("agenda.day").menuPath);assertEquals("Beeld",command("agenda.calendar-sets").group);assertEquals(listOf("Kalenders"),command("agenda.calendar-sets").menuPath);assertEquals("Beeld",command("agenda.previous").group);assertEquals(listOf("Navigatie"),command("agenda.previous").menuPath)
  command("agenda.day").action();assertTrue(command("agenda.day").checkedNow!!());assertFalse(command("agenda.week").checkedNow!!());command("agenda.week").action();assertTrue(command("agenda.week").checkedNow!!())
  assertFalse(command("agenda.delete").enabledNow!!())
 }
 @Test fun bothOverviewsKeepCustomColorVisibleAndMigrateLastView(){
  activity.getSharedPreferences("agenda-view",0).edit().putBoolean("day",true).commit()
  AgendaUiEngineShadow.entries=JSONArray().put(JSONObject().put("id","event").put("title","Color").put("calendarKey","fixture").put("date",java.time.LocalDate.now().toString()).put("time","09:00").put("duration",60))
  val root=AgendaApp().create(host);activity.setContentView(root);idle();assertTrue(command("agenda.day").checkedNow!!());val book=all(root).first{it.javaClass.simpleName=="AgendaBook"}
  repeat(3){idle();AgendaOverview.worker.submit{}.get();idle()}
  book.javaClass.getDeclaredField("appearances").apply{isAccessible=true}.set(book,JSONArray().put(JSONObject().put("calendarKey","fixture").put("color","#CC1234")))
  book.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY));book.layout(0,0,1000,500)
  for(mode in listOf("busy","year"))for(style in listOf("light","dark")){UiStyle.set(activity,style);command("agenda.$mode").action();val bitmap=android.graphics.Bitmap.createBitmap(1000,500,android.graphics.Bitmap.Config.ARGB_8888);book.draw(android.graphics.Canvas(bitmap));val pixels=IntArray(500000);bitmap.getPixels(pixels,0,1000,0,0,1000,500);assertTrue("$mode $style color",pixels.count{it==Color.rgb(204,18,52)}>10);bitmap.recycle()}
  AgendaApp().create(host);idle();assertTrue(command("agenda.year").checkedNow!!())
 }
 @Test fun overviewDetailsScrollByTouchAndKeyboardWithoutMovingTheDate(){
  AgendaUiEngineShadow.entries=JSONArray().apply{for(n in 0..29)put(JSONObject().put("id","event-$n").put("title","Appointment $n").put("calendarKey","fixture").put("date",java.time.LocalDate.now().toString()).put("time","09:00"))}
  val root=AgendaApp().create(host);activity.setContentView(root);idle();val book=all(root).first{it.javaClass.simpleName=="AgendaBook"};repeat(3){idle();AgendaOverview.worker.submit{}.get();idle()}
  book.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY));book.layout(0,0,1000,500)
  val bitmap=android.graphics.Bitmap.createBitmap(1000,500,android.graphics.Bitmap.Config.ARGB_8888)
  for(mode in listOf("busy","year")){
   command("agenda.$mode").action();book.draw(android.graphics.Canvas(bitmap));val date=get(book,"date");val top=get(book,"detailsTop") as Float
   assertTrue((get(book,"detailsMaxScroll") as Float)>0)
   fun touch(action:Int,y:Float){val e=MotionEvent.obtain(0,10,action,100f,y,0);book.onTouchEvent(e);e.recycle()}
   touch(MotionEvent.ACTION_DOWN,top+30);touch(MotionEvent.ACTION_MOVE,top-70);touch(MotionEvent.ACTION_UP,top-70)
   val offset=get(book,"detailsScroll") as Float;assertTrue(offset>0);assertEquals(date,get(book,"date"))
   book.onKeyDown(KeyEvent.KEYCODE_DPAD_UP,KeyEvent(0,0,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP,0,KeyEvent.META_SHIFT_ON));assertTrue((get(book,"detailsScroll") as Float)<offset);assertEquals(date,get(book,"date"));assertTrue(command("agenda.$mode").checkedNow!!())
  };bitmap.recycle()
 }
 @Test fun overviewCommandsNavigateClampAndDrillDownWithoutWrites(){
  val root=AgendaApp().create(host);activity.setContentView(root);idle();val book=all(root).first{it.javaClass.simpleName=="AgendaBook"}
  val go=book.javaClass.getDeclaredMethod("go",java.time.LocalDate::class.java).apply{isAccessible=true}
  go.invoke(book,java.time.LocalDate.of(2024,1,31));command("agenda.year").action();assertTrue(command("agenda.year").checkedNow!!());assertFalse(command("agenda.delete").enabledNow!!())
  book.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));assertEquals(java.time.LocalDate.of(2024,2,29),get(book,"date"))
  command("agenda.next").action();assertEquals(java.time.LocalDate.of(2025,2,28),get(book,"date"))
  book.onKeyDown(KeyEvent.KEYCODE_ENTER,KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER));assertTrue(command("agenda.day").checkedNow!!())
  command("agenda.busy").action();val date=get(book,"date") as java.time.LocalDate;command("agenda.next").action();assertEquals(date.plusWeeks(4),get(book,"date"))
  assertFalse(AgendaUiEngineShadow.calls.any{it in listOf("agenda_put","agenda_delete","office_calendar_submit")})
 }
 /** The calendar colour is a round bullet; legacy Robolectric graphics only fill rectangles, so render natively. */
 @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
 @Test fun weekViewPaintsCalendarColorInsideTheEntryClip(){
  AgendaUiEngineShadow.entries=JSONArray().put(JSONObject().put("id","color-event").put("title","Colored event").put("calendarKey","fixture").put("date",java.time.LocalDate.now().toString()).put("time","09:00"))
  val root=AgendaApp().create(host);activity.setContentView(root);idle();val book=all(root).first{it.javaClass.simpleName=="AgendaBook"}
  book.javaClass.getDeclaredField("appearances").apply{isAccessible=true}.set(book,JSONArray().put(JSONObject().put("calendarKey","fixture").put("color","#CC1234")))
  command("agenda.week").action();book.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY));book.layout(0,0,1000,500)
  val bitmap=android.graphics.Bitmap.createBitmap(1000,500,android.graphics.Bitmap.Config.ARGB_8888);book.draw(android.graphics.Canvas(bitmap));val pixels=IntArray(500000);bitmap.getPixels(pixels,0,1000,0,0,1000,500);assertTrue(pixels.any{it==Color.rgb(204,18,52)});bitmap.recycle()
 }
 @Test fun liveThemeKeepsDateScrollAndOpenAppointmentDraftWithoutWrites(){
  val root=AgendaApp().create(host);activity.setContentView(root);idle();val book=all(root).first{it.javaClass.simpleName=="AgendaBook"};command("agenda.new").action()
  val dialog=PopupRegistry.active().last();val input=all(dialog.window!!.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Afspraaktekst"};input.setText("Unsubmitted user appointment");input.setSelection(2,8)
  val date=get(book,"date");val scroll=(get(book,"dayScroll") as FloatArray).clone();val before=AgendaUiEngineShadow.calls.toList()
  for(style in listOf("light","dark")){UiStyle.set(activity,style);assertEquals("Unsubmitted user appointment",input.text.toString());assertEquals(2,input.selectionStart);assertEquals(8,input.selectionEnd);assertEquals(date,get(book,"date"));assertArrayEquals(scroll,get(book,"dayScroll") as FloatArray,0f);assertEquals(UiStyle.current().ink,input.currentTextColor);assertEquals(before,AgendaUiEngineShadow.calls)}
 }
 @Test fun dayViewHintsEntriesOutsideTheHourWindowAndWeekCountsOverflow(){
  val today=java.time.LocalDate.now().toString();fun e(id:String,time:String)=JSONObject().put("id",id).put("title","Event $id").put("date",today).put("time",time)
  AgendaUiEngineShadow.entries=JSONArray().put(e("early","05:00")).put(e("mid","09:00")).put(e("late","23:30"))
  val root=AgendaApp().create(host);activity.setContentView(root);idle();val book=all(root).first{it.javaClass.simpleName=="AgendaBook"}
  book.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY));book.layout(0,0,1000,500)
  command("agenda.day").action();book.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1000,500,android.graphics.Bitmap.Config.ARGB_8888)))
  assertTrue(book.contentDescription.toString(),book.contentDescription.toString().endsWith("1 eerder, 1 later"))
  command("agenda.week").action();book.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1000,500,android.graphics.Bitmap.Config.ARGB_8888)))
  assertFalse(book.contentDescription.toString(),book.contentDescription.toString().contains("eerder"))
 }
}
