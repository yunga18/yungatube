package com.yunga.yungatube;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen settings page grouped in sections, like YouTube's. */
public class SettingsActivity extends Activity {
    /** Tells MainActivity to reload (source or subscriptions changed) or recreate (theme). */
    static boolean contentChanged, themeChanged;

    private static final int PICK_SUBSCRIPTIONS=41;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LinearLayout list;

    static void open(Activity from,boolean startImport){
        Intent intent=new Intent(from,SettingsActivity.class);
        intent.putExtra("import",startImport);
        from.startActivity(intent);
    }

    @Override protected void onCreate(Bundle state){
        Ui.theme(this);
        super.onCreate(state);
        Ui.lightBars(this);
        LinearLayout root=Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        Ui.insets(this,root);

        LinearLayout bar=Ui.horizontal(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,12),Ui.dp(this,4));
        TextView back=Ui.icon(this,"‹","Volver");
        back.setTextSize(30);
        back.setOnClickListener(v->finish());
        bar.addView(back,Ui.lp(this,44,44));
        bar.addView(Ui.text(this,"Configuración",19,Ui.WHITE,true));
        root.addView(bar);

        ScrollView scroll=new ScrollView(this);
        list=Ui.vertical(this);
        list.setPadding(0,0,0,Ui.dp(this,30));
        scroll.addView(list);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        render();
        Ui.remoteFocus(this);
        if(state==null && getIntent().getBooleanExtra("import",false))importHelp();
    }

    private void render(){
        list.removeAllViews();
        section("General");
        row("Tema",themeLabel(Ui.themeMode(this)),this::themePicker);
        row("Color de la app",Ui.ACCENT_NAMES[Ui.accentIndex(this)],this::accentPicker);
        toggle("Reproducción automática","Al terminar un video empieza el siguiente recomendado",
            Prefs.autoplay(this),on->Prefs.toggleAutoplay(this));
        toggle("Ventana flotante automática","Al salir de la app el video sigue en una ventanita",
            getSharedPreferences(Api.PREFS,0).getBoolean("auto_pip",true),
            on->getSharedPreferences(Api.PREFS,0).edit().putBoolean("auto_pip",on).apply());
        toggle("Gestos de brillo y volumen","En pantalla completa, deslizar a la izquierda cambia el brillo "+
            "y a la derecha el volumen",Prefs.swipeAdjust(this),on->Prefs.setSwipeAdjust(this,on));
        toggle("Saltar patrocinios (SponsorBlock)","Omite anuncios dentro del video y autopromociones",
            Prefs.sponsorBlock(this),on->Prefs.toggleSponsorBlock(this));

        section("Suscripciones e historial");
        int subs=Store.subscriptions(this).length();
        row("⇩ Importar suscripciones de YouTube",
            subs==0?"Trae tus canales con el archivo de Google Takeout"
                :"Sigues "+subs+(subs==1?" canal":" canales")+" · toca para importar más",
            this::importHelp);
        row("Borrar historial de reproducción","«Para ti» volverá a empezar desde cero",()->
            new AlertDialog.Builder(this).setTitle("Borrar historial")
                .setMessage("¿Eliminar todo lo que viste? También se reinician las recomendaciones de «Para ti».")
                .setPositiveButton("Borrar",(d,w)->{
                    Store.clearHistory(this);
                    contentChanged=true;
                    Toast.makeText(this,"Historial borrado",Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Cancelar",null).show());

        section("Fuente de videos");
        row("Fuente",Api.useDirect(this)?"Directa (NewPipe) · recomendada":"Invidious · "+Api.configured(this),
            this::serverPicker);

        section("Actualizaciones");
        row("⟳ Buscar actualizaciones","Versión instalada: "+Ui.version(this),()->Updater.check(this,true));

        section("Acerca de");
        row("Información de versión y funciones","YungaTube "+Ui.version(this),this::showVersionInfo);
        row("Privacidad y limitaciones","Qué se guarda y qué no incluye la app",this::privacy);
    }

    // ----------------------------------------------------------------- rows

    private void section(String name){
        if(list.getChildCount()>0)list.addView(Ui.divider(this),Ui.lp(this,-1,1));
        TextView t=Ui.text(this,name,14,Ui.ACCENT,true);
        t.setPadding(Ui.dp(this,18),Ui.dp(this,18),Ui.dp(this,18),Ui.dp(this,6));
        list.addView(t);
    }

    private LinearLayout rowBox(String title,String subtitle){
        LinearLayout box=Ui.horizontal(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.dp(this,18),Ui.dp(this,12),Ui.dp(this,18),Ui.dp(this,12));
        box.setMinimumHeight(Ui.dp(this,60));
        LinearLayout texts=Ui.vertical(this);
        texts.addView(Ui.text(this,title,16,Ui.WHITE,false));
        if(subtitle!=null && !subtitle.isEmpty()){
            TextView s=Ui.text(this,subtitle,13,Ui.MUTED,false);
            s.setPadding(0,Ui.dp(this,2),0,0);
            texts.addView(s);
        }
        box.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        list.addView(box,Ui.lp(this,-1,-2));
        return box;
    }

    private void row(String title,String subtitle,Runnable click){
        LinearLayout box=rowBox(title,subtitle);
        box.setClickable(true);
        box.setFocusable(true);
        box.setBackgroundResource(android.R.drawable.list_selector_background);
        box.setOnClickListener(v->click.run());
    }

    private interface OnToggle{void changed(boolean on);}

    private void toggle(String title,String subtitle,boolean value,OnToggle change){
        LinearLayout box=rowBox(title,subtitle);
        Switch sw=new Switch(this);
        sw.setChecked(value);
        sw.setClickable(false);
        sw.setFocusable(false);
        box.addView(sw);
        box.setClickable(true);
        box.setFocusable(true);
        box.setBackgroundResource(android.R.drawable.list_selector_background);
        box.setOnClickListener(v->{
            sw.setChecked(!sw.isChecked());
            change.changed(sw.isChecked());
        });
    }

    // -------------------------------------------------------------- dialogs

    private static String themeLabel(String mode){
        return "dark".equals(mode)?"Oscuro":("light".equals(mode)?"Claro":"Según el sistema");
    }

    private void themePicker(){
        String[] modes={"system","light","dark"};
        String[] labels={"Según el sistema","Claro","Oscuro"};
        int current=java.util.Arrays.asList(modes).indexOf(Ui.themeMode(this));
        new AlertDialog.Builder(this).setTitle("Tema")
            .setSingleChoiceItems(labels,Math.max(0,current),(d,which)->{
                d.dismiss();
                if(!modes[which].equals(Ui.themeMode(this))){
                    Ui.setThemeMode(this,modes[which]);
                    themeChanged=true;
                    recreate();
                }
            }).setNegativeButton("Cancelar",null).show();
    }

    /** Palette of accent colours: tabs, buttons, switches, progress bars and the player. */
    private void accentPicker(){
        int current=Ui.accentIndex(this);
        LinearLayout grid=Ui.vertical(this);
        grid.setPadding(Ui.dp(this,12),Ui.dp(this,8),Ui.dp(this,12),0);
        AlertDialog[] dialog=new AlertDialog[1];
        LinearLayout row=null;
        int perRow=4;
        for(int i=0;i<Ui.ACCENT_KEYS.length;i++){
            if(i%perRow==0){
                row=Ui.horizontal(this);
                grid.addView(row,Ui.lp(this,-1,-2));
            }
            final int index=i;
            int color=Ui.dark?Ui.ACCENT_DARK[i]:Ui.ACCENT_LIGHT[i];
            LinearLayout cell=Ui.vertical(this);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0,Ui.dp(this,8),0,Ui.dp(this,8));
            TextView dot=Ui.text(this,i==current?"✓":"",20,android.graphics.Color.WHITE,true);
            dot.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable circle=Ui.oval(color);
            if(i==current)circle.setStroke(Ui.dp(this,3),Ui.WHITE);
            dot.setBackground(circle);
            cell.addView(dot,Ui.lp(this,46,46));
            TextView name=Ui.text(this,Ui.ACCENT_NAMES[i],12,Ui.WHITE,i==current);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0,Ui.dp(this,4),0,0);
            cell.addView(name);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription(Ui.ACCENT_NAMES[i]);
            cell.setOnClickListener(v->{
                if(dialog[0]!=null)dialog[0].dismiss();
                if(index==Ui.accentIndex(this))return;
                Ui.setAccent(this,index);
                themeChanged=true;
                recreate();
            });
            row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        }
        int left=Ui.ACCENT_KEYS.length%perRow;
        if(left>0)for(int k=left;k<perRow;k++)row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        TextView note=Ui.text(this,"Se usa en las pestañas, botones, interruptores, barras de progreso y el reproductor.",
            13,Ui.MUTED,false);
        note.setPadding(Ui.dp(this,8),Ui.dp(this,10),Ui.dp(this,8),0);
        grid.addView(note);
        dialog[0]=new AlertDialog.Builder(this).setTitle("Color de la app")
            .setView(grid).setNegativeButton("Cerrar",null).show();
    }

    private void showVersionInfo() {
        new AlertDialog.Builder(this)
            .setTitle("YungaTube · versión "+Ui.version(this))
            .setMessage("Edición instalada: "+getPackageName()+
                "\n\nPara encontrar los controles de reproducción, abre un video "+
                "y toca «☾ Funciones» en la barra superior. Allí están "+
                "Temporizador, calidad, velocidad, ventana flotante, solo "+
                "audio, descargas, Ver después y favoritos.\n\n"+
                "Si la app muestra otro número de versión, estás abriendo "+
                "una instalación anterior.")
            .setPositiveButton("Entendido",null).show();
    }

    private void serverPicker(){
        String[] options={
            "Directa · NewPipe (recomendada)",
            "Nadeko","NerdVPN","ChocolateMoo","Tiekoetter",
            "Servidor HTTPS propio..."
        };
        new AlertDialog.Builder(this).setTitle("Fuente para obtener videos")
            .setMessage("La fuente directa consulta YouTube sin iniciar sesión. "+
                "Las instancias de Invidious son servicios de terceros y pueden fallar.")
            .setItems(options,(d,index)->{
                if(index==0){Api.selectDirect(this);contentChanged=true;render();}
                else if(index<=Api.INSTANCES.length){
                    Api.setInstance(this,Api.INSTANCES[index-1]);
                    contentChanged=true;
                    render();
                }else customServer();
            }).setNegativeButton("Cancelar",null).show();
    }

    private void customServer(){
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setText(Api.configured(this));
        new AlertDialog.Builder(this).setTitle("Servidor Invidious HTTPS")
            .setView(input)
            .setPositiveButton("Aplicar",(d,w)->{
                String entered=Api.validate(input.getText().toString());
                if(entered==null)
                    Toast.makeText(this,"Introduce un dominio HTTPS válido",Toast.LENGTH_LONG).show();
                else{Api.setInstance(this,entered);contentChanged=true;render();}
            }).setNegativeButton("Cancelar",null).show();
    }

    private void privacy(){
        new AlertDialog.Builder(this).setTitle("Sobre YungaTube")
            .setMessage("YungaTube es una aplicación independiente y no está afiliada "+
                "a YouTube. No solicita una cuenta de Google. Los favoritos, "+
                "el historial y las listas se guardan localmente. "+
                "El modo directo consulta servidores de YouTube; las instancias "+
                "Invidious son servicios de terceros. "+
                "La reproducción y las descargas dependen de los formatos "+
                "disponibles y pueden dejar de funcionar. No incluye YouTube "+
                "Music Premium, beneficios de membresía ni contenido protegido.")
            .setPositiveButton("Entendido",null).show();
    }

    // ---------------------------------------------------------- import

    private void importHelp(){
        new AlertDialog.Builder(this).setTitle("Importar suscripciones")
            .setMessage("Trae los canales que sigues en YouTube sin iniciar sesión:\n\n"+
                "1. En el navegador entra a takeout.google.com con tu cuenta.\n"+
                "2. Pulsa «Anular selección» y marca solo «YouTube y YouTube Music».\n"+
                "3. En «Todos los datos de YouTube incluidos» deja solo «suscripciones».\n"+
                "4. Crea la exportación y descarga el archivo .zip (pesa menos de 1 MB).\n"+
                "5. Vuelve aquí, toca «Elegir archivo» y selecciona ese .zip "+
                "(o el subscriptions.csv que trae dentro).\n\n"+
                "También sirve la exportación de suscripciones de NewPipe (.json). "+
                "Cada persona puede importar las suyas en su propio teléfono.")
            .setPositiveButton("Elegir archivo",(d,w)->pickSubscriptions())
            .setNegativeButton("Cancelar",null).show();
    }

    private void pickSubscriptions(){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        try{startActivityForResult(pick,PICK_SUBSCRIPTIONS);}
        catch(Exception e){
            Toast.makeText(this,"Este equipo no tiene un selector de archivos. "+
                "Importa desde el teléfono.",Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_SUBSCRIPTIONS || result!=RESULT_OK || data==null || data.getData()==null)return;
        Uri file=data.getData();
        Toast.makeText(this,"Leyendo suscripciones…",Toast.LENGTH_SHORT).show();
        executor.execute(()->{
            String message;
            try{
                java.util.Map<String,String> channels=Importer.read(this,file);
                int added=Store.addSubscriptions(this,channels);
                int already=channels.size()-added;
                message=added==0?"Ya seguías los "+channels.size()+" canales de ese archivo."
                    :"Se importaron "+added+" canales"+(already>0?" ("+already+" ya los seguías)":"")+
                    ".\n\nSus videos salen en «Seguidos», sus Shorts en «Shorts» y "+
                    "también ayudan a «Para ti».";
                if(added>0)contentChanged=true;
            }catch(Exception e){
                message="No se pudo importar.\n"+e.getMessage();
            }
            final String text=message;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed())return;
                render();
                new AlertDialog.Builder(this).setTitle("Importar suscripciones")
                    .setMessage(text).setPositiveButton("Listo",null).show();
            });
        });
    }

    @Override protected void onDestroy(){
        executor.shutdownNow();
        super.onDestroy();
    }
}
