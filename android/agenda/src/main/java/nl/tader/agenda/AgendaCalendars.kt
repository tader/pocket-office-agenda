package nl.tader.agenda

import android.content.Context
import android.widget.EditText
import nl.tader.bridge.Engine
import nl.tader.toolkit.*
import org.json.*

/** Synced set definitions, with a device-local active selection. */
internal class AgendaCalendars(private val context:Context,private val engine:Engine,private val error:(String)->Unit,private val changed:()->Unit){
 private val prefs=context.getSharedPreferences("agenda-calendars",0)
 private var sets=JSONArray()
 private var sources=JSONArray()
 private var selected=prefs.getString("selected","all")?:"all"
 private var manual=members(JSONArray(prefs.getString("members","[]")))
 private fun members(a:JSONArray?)=if(a==null)emptySet<String>()else(0 until a.length()).map{a.getString(it)}.toSet()
 fun label():String=when(selected){"all"->Ui.text("Alle");"manual"->Ui.text("Selectie");else->(0 until sets.length()).map{sets.getJSONObject(it)}.firstOrNull{it.getString("id")==selected}?.getJSONObject("payload")?.optString("title")?:Ui.text("Set niet beschikbaar")}
 fun context()=JSONObject().put("activeSet",selected).put("label",label())
 fun suffix()=if(selected=="all")""else " · ${label()}"
 // Membership is computed once per selection/definition change, not per painted event.
 private var cachedSets:JSONArray?=null
 private var cachedSelection=""
 private var cachedManual:Set<String>?=null
 private var visibleMembers=emptySet<String>()
 fun accepts(entry:JSONObject):Boolean{
  if(selected=="all")return true
  if(cachedSets!==sets||cachedSelection!=selected||cachedManual!==manual){
   visibleMembers=if(selected=="manual")manual else(0 until sets.length()).map{sets.getJSONObject(it)}.firstOrNull{it.getString("id")==selected}?.getJSONObject("payload")?.optJSONArray("members")?.let{members(it)}?:emptySet()
   cachedSets=sets;cachedSelection=selected;cachedManual=manual
  }
  return (entry.optJSONObject("external")?.optString("sourceId")?:"local") in visibleMembers
 }

 fun load(value:JSONArray){sources=value;engine.call(JSONObject().put("op","office_agenda_sets"),{v->val next=v as JSONArray;if(next.toString()!=sets.toString()){sets=next;changed()}},{error(it)})}
 fun reset(){activate("all")}
 private fun activate(id:String){selected=id;prefs.edit().putString("selected",id).apply();changed()}
 private fun choices():List<Pair<String,String>>{val out=mutableListOf("local" to Ui.text("Lokale agenda"));for(n in 0 until sources.length()){val s=sources.getJSONObject(n);out+=s.getString("sourceId") to s.optString("label",s.getString("sourceId"))};return out}
 fun select(){val rows=(0 until sets.length()).map{sets.getJSONObject(it)};val labels=listOf("Alle","Kalenders selecteren…")+rows.map{it.getJSONObject("payload").getString("title")};EpocDialogBuilder(context).titleUi("Kalenders").itemsUi({(listOf(Ui.text("Alle"),Ui.text("Kalenders selecteren…"))+rows.map{it.getJSONObject("payload").getString("title")}).toTypedArray()}){_,n->when(n){0->activate("all");1->{val initial=if(selected=="all")choices().map{it.first}.toSet()else if(selected=="manual")manual else rows.firstOrNull{it.getString("id")==selected}?.getJSONObject("payload")?.optJSONArray("members")?.let{members(it)}?:emptySet();editMembers(initial){selection->manual=selection;prefs.edit().putString("members",JSONArray(selection.toList()).toString()).apply();activate("manual")}};else->activate(rows[n-2].getString("id"))}}.negativeUi("Annuleren",null).showUi()}
 private fun editMembers(initial:Set<String>,done:(Set<String>)->Unit){val options=choices().toMutableList();initial.filter{id->options.none{it.first==id}}.forEach{options+=it to Ui.format("Niet beschikbaar · %1\$s",it)};val checked=initial.toMutableSet();EpocDialogBuilder(context).titleUi("Zichtbare kalenders").multiChoiceUi({options.map{(id,label)->when{ id=="local"->Ui.text("Lokale agenda");(0 until sources.length()).none{sources.getJSONObject(it).optString("sourceId")==id}->Ui.format("Niet beschikbaar · %1\$s",id);else->label}}.toTypedArray()},options.map{it.first in checked}.toBooleanArray()){_,n,on->if(on)checked.add(options[n].first)else checked.remove(options[n].first)}.positiveUi("Bewaren"){_,_->done(checked)}.negativeUi("Annuleren",null).showUi()}
 fun manage(){val rows=(0 until sets.length()).map{sets.getJSONObject(it)};EpocDialogBuilder(context).titleUi("Kalendersets beheren").itemsUi({(listOf(Ui.text("Nieuwe set…"))+rows.map{it.getJSONObject("payload").getString("title")}).toTypedArray()}){_,n->if(n==0)edit(null)else{val row=rows[n-1];EpocDialogBuilder(context).setTitle(row.getJSONObject("payload").getString("title")).itemsUi(arrayOf("Bewerken / hernoemen","Verwijderen")){_,action->if(action==0)edit(row)else EpocDialogBuilder(context).titleUi("Kalenderset verwijderen?").positiveUi("Ja"){_,_->save(row.getString("id"),row.getJSONObject("payload"),true)}.negativeUi("Nee",null).showUi()}.showUi()}}.negativeUi("Annuleren",null).showUi()}
 private fun edit(row:JSONObject?){val name=EditText(context).apply{setSingleLine(true);filters=arrayOf(android.text.InputFilter.LengthFilter(100));setText(row?.getJSONObject("payload")?.optString("title")?:"")};EpocDialogBuilder(context).titleUi("Naam kalenderset").setView(name).positiveUi("Volgende"){_,_->val title=name.text.toString().trim();if(title.isEmpty()){error("Vul een setnaam in")}else editMembers(row?.getJSONObject("payload")?.optJSONArray("members")?.let{members(it)}?:choices().map{it.first}.toSet()){selection->save(row?.getString("id"),JSONObject().put("title",title).put("members",JSONArray(selection.toList())),false)}}.negativeUi("Annuleren",null).showUi()}
 private fun save(id:String?,payload:JSONObject,deleted:Boolean){val r=JSONObject().put("op","office_agenda_set").put("payload",payload).put("deleted",deleted);if(id!=null)r.put("id",id);engine.call(r,{v->if(deleted&&selected==id)activate("all");if(!deleted)activate((v as JSONObject).getString("id"));load(sources)},{error(it)})}
}
