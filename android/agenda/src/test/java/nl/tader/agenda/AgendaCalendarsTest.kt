package nl.tader.agenda
import nl.tader.bridge.Engine
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgendaCalendarsTest{
 @Before fun languageFixture(){nl.tader.toolkit.Ui.setLanguage(context,"nl")}
 private val context get()=RuntimeEnvironment.getApplication()
 private fun filter(selected:String="all",members:List<String> = emptyList()):AgendaCalendars{context.getSharedPreferences("agenda-calendars",0).edit().clear().putString("selected",selected).putString("members",JSONArray(members).toString()).commit();return AgendaCalendars(context,Engine(context),{fail(it)},{})}
 private fun entry(source:String?=null)=JSONObject().apply{if(source!=null)put("external",JSONObject().put("sourceId",source))}
 @Test fun allIncludesLocalAndNewlyAddedCalendars(){val f=filter();assertTrue(f.accepts(entry()));assertTrue(f.accepts(entry("new-source")))}
 @Test fun manualSelectionDistinguishesLocalAndExternalAndCanBeEmpty(){val f=filter("manual",listOf("source-a"));assertTrue(f.accepts(entry("source-a")));assertFalse(f.accepts(entry()));assertFalse(f.accepts(entry("source-b")));assertFalse(filter("manual").accepts(entry()))}
 @Test fun renamedSetsRetainIdentityAndMissingSourcesRemainSelected(){val f=filter("set-id");f.javaClass.getDeclaredField("sets").apply{isAccessible=true}.set(f,JSONArray().put(JSONObject().put("id","set-id").put("payload",JSONObject().put("title","Family renamed").put("members",JSONArray(listOf("local","unavailable-source"))))));assertEquals("Family renamed",f.label());assertTrue(f.accepts(entry()));assertTrue(f.accepts(entry("unavailable-source")));assertFalse(f.accepts(entry("other")))}
 @Test fun missingSetNeverSilentlyBroadensSelection(){val f=filter("deleted-set");assertEquals("Set niet beschikbaar",f.label());assertFalse(f.accepts(entry()));assertFalse(f.accepts(entry("work")))}
}
