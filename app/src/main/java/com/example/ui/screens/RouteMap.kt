package com.example.ui.screens

import android.content.Context
import android.graphics.*
import android.location.Location
import android.view.*
import android.widget.FrameLayout
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.*
import org.maplibre.android.maps.*
import kotlin.math.*

internal data class Pin(val name:String,val pos:LatLng)
internal data class Shape(val line:List<LatLng>,val stops:List<Pin>)
private fun JSONArray.xy(i:Int=0)=LatLng(getDouble(i+1),getDouble(i))
private fun JSONArray.pins()=List(length()){ getJSONArray(it).run{Pin(getString(0),xy(1))} }
internal class Atlas(c:Context){
    private val data=JSONObject(c.assets.open("lines.json").bufferedReader().use{it.readText()})
    val nearby=data.getJSONArray("near").pins()
    fun shape(id:String,d:Int):Shape?{
        val a=data.optJSONArray(id)?.optJSONObject(d)?:return null
        val line=a.getJSONArray("line")
        return Shape(List(line.length()){line.getJSONArray(it).xy()},a.getJSONArray("stops").pins())
    }
}
internal data class Scene(val shape:Shape,val reverse:Boolean,val times:List<String>,val index:Int,
                          val gps:Location?,val focus:LatLng?,val revision:Int,val nearby:Pin?)

// Project against the native camera so arrows follow bends, zoom and rotation.
private class Overlay(c:Context):View(c){
    var map:MapLibreMap?=null
    var scene:Scene?=null
    val unit=resources.displayMetrics.density
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND;textAlign=Paint.Align.CENTER
        typeface=Typeface.DEFAULT_BOLD
    }
    private val white=Color.WHITE
    override fun onDraw(canvas:Canvas){
        val s=scene?:return
        val projection=map?.projection?:return
        val color=if(s.reverse)0xffb64009.toInt() else 0xff125acb.toInt()
        fun stroke(path:Path,shade:Int,w:Float){
            ink.color=shade;ink.style=Paint.Style.STROKE;ink.strokeWidth=w*unit
            canvas.drawPath(path,ink)
        }
        val center=s.shape.line.map{projection.toScreenLocation(it)}
        // Keep to the right of the travel direction on retraced streets.
        val pts=center.mapIndexed{i,p->
            val a=center[maxOf(i-1,0)];val b=center[minOf(i+1,center.lastIndex)]
            val dx=b.x-a.x;val dy=b.y-a.y
            val scale=3.3f*unit/maxOf(1f,hypot(dx,dy))
            PointF(p.x-dy*scale,p.y+dx*scale)
        }
        val path=Path()
        pts.forEachIndexed{i,p->if(i==0)path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)}
        stroke(path,white,8f);stroke(path,color,5f)
        var left=30*unit
        for(i in 1 until pts.size){
            val a=pts[i-1];val b=pts[i]
            val dx=b.x-a.x;val dy=b.y-a.y;val len=hypot(dx,dy)
            if(len<0.01f)continue
            while(left<len){
                val x=a.x+dx*left/len;val y=a.y+dy*left/len
                if(x in 0f..width.toFloat() && y in 0f..height.toFloat()){
                    canvas.save();canvas.translate(x,y);canvas.rotate(atan2(dy,dx)*180f/PI.toFloat())
                    val arrow=Path().apply{moveTo(-5*unit,-5*unit);lineTo(2*unit,0f);lineTo(-5*unit,5*unit)}
                    stroke(arrow,color,5f);stroke(arrow,white,2f);canvas.restore()
                }
                left+=58*unit
            }
            left-=len
        }
        fun dot(p:PointF,r:Float,col:Int){
            ink.style=Paint.Style.FILL;ink.color=col;canvas.drawCircle(p.x,p.y,unit*r,ink)
        }
        val used=mutableListOf<RectF>()
        val pos=s.shape.stops.map{projection.toScreenLocation(it.pos)}
        pos.forEach{dot(it,5f,color);dot(it,3f,white)}
        ink.textSize=12*unit
        val indices=pos.indices.sortedBy{when(it){s.index->0;0,pos.lastIndex->1;else->2}}
        for(i in indices){
            val p=pos[i]
            if(p.x !in 0f..width.toFloat() || p.y !in 0f..height.toFloat())continue
            val time=s.times.getOrNull(i).orEmpty()
            val label=if(time.isBlank())"${i+1}" else time
            val half=ink.measureText(label)/2+6*unit
            val x=p.x.coerceIn(half,max(half,width-half))
            val y=if(p.y<36*unit)p.y+21*unit else p.y-21*unit
            val rect=RectF(x-half,y-11*unit,x+half,y+11*unit)
            if(used.any{RectF.intersects(it,rect)})continue
            used.add(rect)
            ink.color=if(i==s.index)0xff172336.toInt() else color
            canvas.drawRoundRect(rect,7*unit,7*unit,ink)
            ink.color=white;canvas.drawText(label,x,y+4*unit,ink)
        }
        pos.getOrNull(s.index)?.let{dot(it,8f,white);dot(it,6f,0xff172336.toInt())}
        s.nearby?.let{val p=projection.toScreenLocation(it.pos);dot(p,9f,white);dot(p,7f,0xff007450.toInt())}
        s.gps?.let{
            val p=projection.toScreenLocation(LatLng(it.latitude,it.longitude))
            val radius=it.accuracy/projection.getMetersPerPixelAtLatitude(it.latitude)
            dot(p,(radius.toFloat()/unit).coerceIn(8f,2000f),0x302050fc)
            dot(p,9f,white);dot(p,6f,0xff2258fd.toInt())
        }
    }
}

@Composable
internal fun RouteMap(scene:Scene,modifier:Modifier,onPick:(Int)->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val pick by rememberUpdatedState(onPick)
    val overlay=remember{Overlay(context)}
    val native=remember{
        MapLibre.getInstance(context.applicationContext)
        MapView(context,MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply{onCreate(null)}
    }
    var ready by remember{mutableStateOf<MapLibreMap?>(null)}
    DisposableEffect(native,lifecycle){
        var alive=true
        val observer=object:DefaultLifecycleObserver{
            override fun onStart(owner:LifecycleOwner)=native.onStart()
            override fun onResume(owner:LifecycleOwner)=native.onResume()
            override fun onPause(owner:LifecycleOwner)=native.onPause()
            override fun onStop(owner:LifecycleOwner)=native.onStop()
        }
        lifecycle.addObserver(observer)
        native.getMapAsync{m->
            if(!alive)return@getMapAsync
            overlay.map=m
            m.addOnCameraMoveListener{overlay.invalidate()}
            m.addOnCameraIdleListener{overlay.invalidate()}
            m.addOnMapClickListener{ll->
                val p=m.projection.toScreenLocation(ll)
                val distances=overlay.scene?.shape?.stops.orEmpty().map{
                    val q=m.projection.toScreenLocation(it.pos)
                    hypot(q.x-p.x,q.y-p.y)
                }
                val index=distances.indices.minByOrNull{distances[it]}
                if(index!=null && distances[index]<32*overlay.unit){pick(index);true}else false
            }
            m.setStyle("https://tiles.openfreemap.org/styles/liberty"){overlay.invalidate()}
            ready=m
        }
        onDispose{
            alive=false;overlay.map=null;lifecycle.removeObserver(observer)
            if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))native.onPause()
            if(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))native.onStop()
            native.onDestroy()
        }
    }
    AndroidView(modifier=modifier,factory={c->object:FrameLayout(c){
        override fun dispatchTouchEvent(e:MotionEvent):Boolean{
            parent?.requestDisallowInterceptTouchEvent(e.actionMasked!=MotionEvent.ACTION_UP && e.actionMasked!=MotionEvent.ACTION_CANCEL)
            return super.dispatchTouchEvent(e)
        }
    }.apply{addView(native);addView(overlay)}},update={overlay.scene=scene;overlay.invalidate()})
    LaunchedEffect(ready,scene.shape,scene.focus,scene.revision){
        val m=ready?:return@LaunchedEffect
        while(native.width<2 || native.height<2)withFrameNanos{}
        val target=scene.focus
        m.moveCamera(if(target!=null)CameraUpdateFactory.newLatLngZoom(target,16.0)
            else CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(scene.shape.line).build(),(32*overlay.unit).toInt()))
        overlay.invalidate()
    }
}
