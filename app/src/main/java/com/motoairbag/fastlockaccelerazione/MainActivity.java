package com.motoairbag.fastlockaccelerazione;

import android.Manifest;
import android.app.*;
import android.os.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.nio.*;
import java.util.*;
import java.io.*;

/**
 * TEST ACCELERAZIONE DI FASTLOCK — versione 1.0
 * Test separato per l'impulso trasmesso alla fune quando il peso tende il tratto libero.
 * Solo l'operatore decide se c'e' stato blocco. NO BLOCCO = eliminazione completa.
 * Il primo impulso viene congelato: i rimbalzi e gli impulsi successivi non sono misurati.
 * 200 Hz nominali: picchi piu' brevi di 5ms potrebbero essere sottostimati.
 */
public class MainActivity extends Activity {
  private static final UUID SERVICE=UUID.fromString("c8c0a708-e361-4b5e-a365-98fa6b0a836f");
  private static final UUID COMMAND=UUID.fromString("d5913036-2d8a-41ee-85b9-4e361aa5c8a7");
  private static final UUID DATA=UUID.fromString("09bf2c52-d1d9-c0b7-4145-475964544307");
  private static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  private static final double G=9.80665, DT=.005;
  private static final int SAVE_CSV=271,SAVE_TRACE=272;
  // Soglia di partenza adattativa, solo per identificare l'impulso; NON filtro statistiche.
  private static final double MIN_TRIGGER_G=.08;
  private static final int PREBUFFER=20;  // 100 ms solo memoria, non filtraggio del picco
  private static final int MAX_IMPULSE_SAMPLES=30; // 150 ms di finestra cautelativa
  private static final int DROP_CONFIRM_SAMPLES=3;
  private final Handler ui=new Handler(Looper.getMainLooper());
  private BluetoothGatt gatt;
  private BluetoothGattCharacteristic command,data;
  private BluetoothLeScanner scanner;
  private boolean scanning=false,ready=false,streaming=false,calibrating=false,calibrated=false,session=false;
  private final Queue<Runnable> operations=new ArrayDeque<>();
  private boolean busy=false;
  private double mgPerBit=.122,zeroY=0,calibrationSum=0,calibrationSqSum=0,calibrationSigmaG=.015;
  private int calibrationN=0,packetCount=0,malformedPackets=0;
  private LinearLayout layout;
  private TextView status,calibrationLamp,indicator,accelValue,progress,summary,history;
  private EditText deviceIdInput,weightInput;
  private String sessionDevice="",sessionWeight="";
  private Button connectButton,calibrateButton,recalibrateButton,startButton,releaseButton,confirmButton,noBlockButton,stopButton,reportButton;
  private final ArrayList<Shot> shots=new ArrayList<>(); // Tutte le prove con esito operatore, anche NO BLOCCO
  private final ArrayList<String> diagnostic=new ArrayList<>();
  private String pendingName="FastLock_accelerazione.csv";
  private long sampleNumber=0,armStartSample=0,impulseStartSample=0;
  private boolean armed=false,impulseStarted=false,impulseFrozen=false;
  private double impulsePeakG=Double.NaN,triggerG=MIN_TRIGGER_G,preliminaryG=Double.NaN;
  private int impulseSamples=0,dropSamples=0,impulseSign=0;
  private final ArrayDeque<Double> prebuffer=new ArrayDeque<>();
  private final ArrayDeque<Double> armedNoise=new ArrayDeque<>();
  private static class Shot {
    final int number;
    final double accelerationG;
    final boolean blocked;
    Shot(int n,double a,boolean confirmedBlock){number=n;accelerationG=a;blocked=confirmedBlock;}
  }
  @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);draw();}
  private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
  private String fmt(double v,int places){return Double.isFinite(v)?String.format(Locale.ITALY,"%."+places+"f",v):"N.D.";}
  private TextView txt(String text,int size){TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(Color.rgb(30,46,57));v.setPadding(dp(6),dp(6),dp(6),dp(6));layout.addView(v);return v;}
  private Button btn(String text,Runnable action){Button b=new Button(this);b.setText(text);layout.addView(b);b.setOnClickListener(v->action.run());return b;}
  private void draw(){
    ScrollView scroll=new ScrollView(this);layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(dp(14),dp(12),dp(14),dp(26));layout.setBackgroundColor(Color.WHITE);scroll.addView(layout);setContentView(scroll);
    ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.fastlock_logo);logo.setAdjustViewBounds(true);
    layout.addView(logo,new LinearLayout.LayoutParams(-1,dp(94)));
    TextView title=txt("TEST ACCELERAZIONE DI FASTLOCK",23);title.setTypeface(null,Typeface.BOLD);
    TextView version=txt("VERSIONE 1.1  |  SOGLIA IMPULSIVA",16);version.setTypeface(null,Typeface.BOLD);version.setTextColor(Color.rgb(115,45,120));
    status=txt("MUSE non collegato",15);
    connectButton=btn("1 · COLLEGA MUSE",this::connectDevice);
    calibrateButton=btn("2 · CALIBRA DA FERMO",this::calibrate);
    recalibrateButton=btn("RICALIBRA MUSE",this::requestRecalibration);
    calibrationLamp=txt("● CALIBRAZIONE NON ESEGUITA",17);calibrationLamp.setTypeface(null,Typeface.BOLD);
    txt("Identificativo Fast Lock / sensibilità:",14);
    deviceIdInput=new EditText(this);deviceIdInput.setSingleLine(true);deviceIdInput.setHint("Es. FL-01 / livello 8");layout.addView(deviceIdInput);
    txt("Peso utilizzato (facoltativo):",14);
    weightInput=new EditText(this);weightInput.setSingleLine(true);weightInput.setHint("Es. 300 g oppure 1 kg");layout.addView(weightInput);
    startButton=btn("3 · INIZIO TEST / NUOVA SESSIONE",this::startSession);
    releaseButton=btn("4 · PRONTO AL RILASCIO",this::armRelease);
    indicator=txt("PESO IN POSIZIONE",18);indicator.setTypeface(null,Typeface.BOLD);
    TextView h=txt("ACCELERAZIONE DEL PRIMO IMPULSO",18);h.setTypeface(null,Typeface.BOLD);
    accelValue=txt("— g",40);accelValue.setTypeface(null,Typeface.BOLD);accelValue.setTextColor(Color.rgb(116,32,115));
    confirmButton=btn("5 · CONFERMA BLOCCO",this::confirmBlock);
    noBlockButton=btn("NO BLOCCO · REGISTRA ESITO",this::noBlock);
    progress=txt("PROVE: 0  |  BLOCCHI: 0  |  NO BLOCCO: 0",17);progress.setTypeface(null,Typeface.BOLD);
    stopButton=btn("STOP / FINE SESSIONE",this::stopSession);
    reportButton=btn("REPORT E GRAFICO",this::showReport);
    summary=txt("BLOCCHI — MIN: —  |  MAX: —  |  MEDIA: —",17);
    history=txt("Nessuna prova registrata",14);
    btn("ESPORTA CSV",()->export(SAVE_CSV));
    btn("ESPORTA TRACCIATO DIAGNOSTICO",()->export(SAVE_TRACE));
    txt("Ogni rilascio misura il primo impulso della fune. CONFERMA BLOCCO e NO BLOCCO salvano entrambi esito e valore; soltanto i BLOCCHI concorrono a minima, massima e media. Non serve inserire l'altezza di caduta. Il picco dipende dal campionamento del MUSE.",13);
    buttons();
  }
  private void msg(String s){ui.post(()->{if(status!=null)status.setText(s);});}
  private void buttons(){ui.post(()->{
    connectButton.setEnabled(!scanning&&!ready);
    calibrateButton.setEnabled(ready&&!session&&!calibrating);
    recalibrateButton.setEnabled(ready&&!calibrating);
    startButton.setEnabled(ready&&calibrated&&!session);
    releaseButton.setEnabled(ready&&calibrated&&session&&!armed);
    confirmButton.setEnabled(session&&armed);
    noBlockButton.setEnabled(session&&armed);
    stopButton.setEnabled(session);
    reportButton.setEnabled(!session&&!shots.isEmpty());
  });}
  private boolean permissions(){
    if(Build.VERSION.SDK_INT>=31){String[] p={Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT};
      if(checkSelfPermission(p[0])!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(p[1])!=PackageManager.PERMISSION_GRANTED){requestPermissions(p,60);return false;}}
    else if(Build.VERSION.SDK_INT>=23&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},60);return false;}
    return true;
  }
  @Override public void onRequestPermissionsResult(int r,String[] p,int[] grants){super.onRequestPermissionsResult(r,p,grants);if(r==60){boolean all=true;for(int g:grants)all&=g==PackageManager.PERMISSION_GRANTED;if(all)connectDevice();else msg("Permessi BLE negati");}}
  private void connectDevice(){
    if(!permissions())return;
    BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);BluetoothAdapter adapter=manager.getAdapter();
    if(adapter==null||!adapter.isEnabled()){msg("Attiva Bluetooth");return;}
    scanner=adapter.getBluetoothLeScanner();if(scanner==null){msg("Scanner BLE non disponibile");return;}
    scanning=true;msg("Ricerca MUSE ...");buttons();scanner.startScan(scanCallback);
    ui.postDelayed(()->{if(scanning){scanner.stopScan(scanCallback);scanning=false;msg("MUSE non trovato");buttons();}},12000);
  }
  private final ScanCallback scanCallback=new ScanCallback(){
    @Override public void onScanResult(int type,ScanResult res){BluetoothDevice dev=res.getDevice();String name=res.getScanRecord()==null?null:res.getScanRecord().getDeviceName();
      if(name==null){try{name=dev.getName();}catch(Exception ignored){}}
      if(name!=null&&name.toLowerCase(Locale.ROOT).contains("muse")&&scanning){scanner.stopScan(this);scanning=false;msg("Connessione a "+name);gatt=dev.connectGatt(MainActivity.this,false,gattCallback,BluetoothDevice.TRANSPORT_LE);buttons();}}
    @Override public void onScanFailed(int code){scanning=false;msg("Errore ricerca BLE: "+code);buttons();}
  };
  private final BluetoothGattCallback gattCallback=new BluetoothGattCallback(){
    @Override public void onConnectionStateChange(BluetoothGatt gg,int code,int state){
      if(state==BluetoothProfile.STATE_CONNECTED){msg("Ricerca servizi MUSE");gg.requestMtu(247);ui.postDelayed(gg::discoverServices,550);}
      else if(state==BluetoothProfile.STATE_DISCONNECTED){gg.close();gatt=null;command=null;data=null;ready=false;streaming=false;session=false;calibrated=false;operations.clear();busy=false;ui.post(()->setCalibrationLamp(false));msg("MUSE scollegato");buttons();}
    }
    @Override public void onServicesDiscovered(BluetoothGatt gg,int code){
      BluetoothGattService svc=gg.getService(SERVICE);if(svc==null){msg("Servizio MUSE v3 assente");return;}
      command=svc.getCharacteristic(COMMAND);data=svc.getCharacteristic(DATA);if(command==null||data==null){msg("Caratteristiche MUSE assenti");return;}
      subscribe(command);subscribe(data);ready=true;msg("Connesso: calibra con fune ferma");buttons();
    }
    @Override public void onDescriptorWrite(BluetoothGatt gg,BluetoothGattDescriptor d,int status){finishOperation();}
    @Override public void onCharacteristicWrite(BluetoothGatt gg,BluetoothGattCharacteristic c,int status){if(status!=BluetoothGatt.GATT_SUCCESS)msg("Errore BLE: "+status);finishOperation();}
    @Override public void onCharacteristicChanged(BluetoothGatt gg,BluetoothGattCharacteristic c,byte[] val){receive(c,val);}
    @Override @SuppressWarnings("deprecation") public void onCharacteristicChanged(BluetoothGatt gg,BluetoothGattCharacteristic c){receive(c,c.getValue());}
  };
  private void enqueue(Runnable action){ui.post(()->{operations.add(action);next();});}
  private void next(){if(busy||operations.isEmpty())return;busy=true;operations.remove().run();}
  private void finishOperation(){ui.post(()->{busy=false;next();});}
  @SuppressWarnings("deprecation") private void subscribe(BluetoothGattCharacteristic c){enqueue(()->{if(gatt==null){finishOperation();return;}
    gatt.setCharacteristicNotification(c,true);BluetoothGattDescriptor d=c.getDescriptor(CCCD);
    if(d==null){finishOperation();return;}d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!gatt.writeDescriptor(d))finishOperation();});}
  @SuppressWarnings("deprecation") private void send(byte[] payload){enqueue(()->{if(gatt==null||command==null){finishOperation();return;}
    command.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);command.setValue(payload);if(!gatt.writeCharacteristic(command))finishOperation();});}
  private void streamingOn(){if(streaming)return;streaming=true;send(new byte[]{0x02,0x05,0x06,0x02,0,0,0x08});}
  private void requestRecalibration(){if(!ready||calibrating)return;
    if(session)new AlertDialog.Builder(this).setTitle("Ricalibrazione")
        .setMessage("Terminare la sessione prima della calibrazione? I risultati restano disponibili fino alla prossima sessione.")
        .setNegativeButton("ANNULLA",null).setPositiveButton("TERMINA E CALIBRA",(d,w)->{stopSession();calibrate();}).show();
    else calibrate();
  }
  private void calibrate(){if(!ready||session)return;calibrationN=0;calibrationSum=0;calibrationSqSum=0;calibrating=true;calibrated=false;
    ui.post(()->setCalibrationLamp(false));streamingOn();msg("Mantieni fune e MUSE immobili per 200 campioni");buttons();}
  private void setCalibrationLamp(boolean done){calibrationLamp.setText(done?"● CALIBRAZIONE OK":"● CALIBRAZIONE NON ESEGUITA");calibrationLamp.setTextColor(done?Color.rgb(12,150,78):Color.GRAY);}

  private void receive(BluetoothGattCharacteristic c,byte[] bytes){
    if(bytes==null)return;
    if(c.getUuid().equals(COMMAND)){
      if(bytes.length>=7&&(bytes[0]&255)==0x00&&(bytes[2]&255)==0x02){
        int code=bytes[4]&0x0c;mgPerBit=(code==0?.122:code==8?.244:code==12?.488:.976);
      }return;
    }
    if(!c.getUuid().equals(DATA)||!streaming)return;
    if(bytes.length!=128){malformedPackets++;return;}
    packetCount++;ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    for(int i=0;i<20;i++){
      int offset=8+i*6;
      double y=b.getShort(offset+2)*mgPerBit*.00980665;
      if(calibrating){calibrationSum+=y;calibrationSqSum+=y*y;calibrationN++;
        if(calibrationN>=200){zeroY=calibrationSum/calibrationN;calibrating=false;calibrated=true;
          double variance=Math.max(0,calibrationSqSum/calibrationN-zeroY*zeroY);
          calibrationSigmaG=Math.sqrt(variance)/G;
          triggerG=Math.max(MIN_TRIGGER_G,5*calibrationSigmaG);
          msg("CALIBRAZIONE OK — Y="+fmt(zeroY/G,2)+" g; rumore="+fmt(calibrationSigmaG,3)+" g; soglia impulso="+fmt(triggerG,3)+" g"+
             (Math.abs(zeroY/G)<.70?". ATTENZIONE: asse Y poco verticale!":""));
          ui.post(()->setCalibrationLamp(true));buttons();}}
      else if(session&&armed)processSample(y);
    }
  }
  // Diagnostica e CSV: mantengono sia BLOCCO sia NO BLOCCO. Le statistiche usano solo BLOCCO.
  private void log(String event,double ag){
    if(diagnostic.size()>=150000)return;
    diagnostic.add(sampleNumber+";"+fmt(sampleNumber*DT,4)+";"+fmt(ag,5)+";"+event);
  }
  private void resetRelease(){
    armed=false;impulseStarted=false;impulseFrozen=false;impulsePeakG=Double.NaN;
    preliminaryG=Double.NaN;impulseSamples=0;dropSamples=0;impulseSign=0;prebuffer.clear();armedNoise.clear();
  }
  private void startSession(){
    if(!calibrated||!ready)return;
    session=true;sessionDevice=deviceIdInput.getText().toString().trim();sessionWeight=weightInput.getText().toString().trim();
    shots.clear();diagnostic.clear();sampleNumber=0;resetRelease();
    msg("SESSIONE AVVIATA");ui.post(()->{accelValue.setText("— g");indicator.setText("Prepara il peso e premi PRONTO AL RILASCIO");updateStatistics();});buttons();
  }
  private void armRelease(){
    if(!session||armed)return;resetRelease();armed=true;armStartSample=sampleNumber;
    log("RILASCIO_AUTORIZZATO",Double.NaN);
    ui.post(()->{accelValue.setText("— g");indicator.setText("ATTENDO IL PRIMO IMPULSO DELLA FUNE");});buttons();
  }
  private void processSample(double y){
    sampleNumber++;
    double ag=(y-zeroY)/G;
    if(impulseFrozen){
      // Dopo il primo impulso nessun rimbalzo puo' alterare il dato.
      if(sampleNumber-impulseStartSample<80)log("DOPO_PRIMO_IMPULSO_IGNORATO",ag);
      return;
    }
    // La fune inizialmente a riposo accelera per l'impulso. Il primo picco e'
    // l'ampiezza massima |Y - calibrazione| della PRIMA escursione impulsiva.
    // Non integriamo e non usiamo altezza, velocita' o arresto come criterio di misura.
    double magnitude=Math.abs(ag);
    if(!impulseStarted){
      prebuffer.addLast(magnitude);while(prebuffer.size()>PREBUFFER)prebuffer.removeFirst();
      log("ATTESA_IMPULSO",ag);
      if(magnitude>=triggerG){
        impulseStarted=true;impulseStartSample=sampleNumber;impulseSamples=1;dropSamples=0;
        impulsePeakG=magnitude;impulseSign=ag>=0?1:-1;
        // Non mescolare la successiva frenata di segno opposto al primo impulso.
        log("INIZIO_PRIMO_IMPULSO",ag);
        ui.post(()->indicator.setText("PRIMO IMPULSO — ACQUISIZIONE PICCO"));
      }
      return;
    }
    impulseSamples++;
    boolean reversal=ag*impulseSign< -Math.max(.04,impulsePeakG*.20);
    // Registra solo il picco della PRIMA escursione: una frenata di segno opposto
    // non puo' sostituirlo con un valore piu' alto.
    if(reversal){dropSamples=DROP_CONFIRM_SAMPLES;}
    else if(ag*impulseSign>impulsePeakG){impulsePeakG=ag*impulseSign;dropSamples=0;}
    else if(ag*impulseSign<Math.max(triggerG*.65,impulsePeakG*.35))dropSamples++;
    else dropSamples=0;
    log(reversal?"INVERSIONE_SEGNO_FRENO":"PRIMO_IMPULSO",ag);
    if(dropSamples>=DROP_CONFIRM_SAMPLES||impulseSamples>=MAX_IMPULSE_SAMPLES){
      impulseFrozen=true;
      log("PICCO_PRIMO_IMPULSO_CONGELATO",impulsePeakG);
      final double shown=impulsePeakG;
      ui.post(()->{accelValue.setText(fmt(shown,3)+" g");indicator.setText("PRIMO IMPULSO ACQUISITO — CONFERMA O NO BLOCCO");});
    }else if(impulseSamples%2==0){
      final double shown=impulsePeakG;
      ui.post(()->accelValue.setText(fmt(shown,3)+" g"));
    }
  }
  private void confirmBlock(){
    if(!session||!armed)return;
    // La conferma richiede una misura conclusa: se non rilevata, NON inventiamo valori.
    // L'operatore puo' comunque confermare il blocco, che apparira' N.D. ed e' escluso dalle statistiche.
    double val=impulseFrozen?impulsePeakG:Double.NaN;
    shots.add(new Shot(shots.size()+1,val,true));
    log(Double.isFinite(val)?"BLOCCO_CONFERMATO":"BLOCCO_CONFERMATO_SENZA_MISURA",val);
    resetRelease();ui.post(()->{indicator.setText(Double.isFinite(val)?"BLOCCO SALVATO — riposiziona il peso":"BLOCCO CONFERMATO, MISURA N.D.");updateStatistics();});buttons();
  }
  private void noBlock(){
    if(!session||!armed)return;
    double val=impulseFrozen?impulsePeakG:Double.NaN;
    shots.add(new Shot(shots.size()+1,val,false));
    log(Double.isFinite(val)?"NO_BLOCCO_REGISTRATO":"NO_BLOCCO_SENZA_MISURA",val);
    resetRelease();ui.post(()->{indicator.setText("NO BLOCCO — prova registrata per la soglia");accelValue.setText(Double.isFinite(val)?fmt(val,3)+" g":"N.D.");updateStatistics();});buttons();
  }
  private void stopSession(){
    if(!session)return;
    if(armed){log("PROVA_INCOMPLETA_ELIMINATA",Double.NaN);resetRelease();}
    session=false;ui.post(()->{indicator.setText("SESSIONE TERMINATA");updateStatistics();showReport();});buttons();
  }
  private int blockCount(){int n=0;for(Shot shot:shots)if(shot.blocked)n++;return n;}
  private int noBlockCount(){return shots.size()-blockCount();}
  private int measuredCount(){int n=0;for(Shot shot:shots)if(Double.isFinite(shot.accelerationG))n++;return n;}
  private double minA(){double x=Double.POSITIVE_INFINITY;for(Shot shot:shots)if(shot.blocked&&Double.isFinite(shot.accelerationG))x=Math.min(x,shot.accelerationG);return x==Double.POSITIVE_INFINITY?Double.NaN:x;}
  private double maxA(){double x=Double.NEGATIVE_INFINITY;for(Shot shot:shots)if(shot.blocked&&Double.isFinite(shot.accelerationG))x=Math.max(x,shot.accelerationG);return x==Double.NEGATIVE_INFINITY?Double.NaN:x;}
  private double maxNoBlock(){double x=Double.NEGATIVE_INFINITY;for(Shot shot:shots)if(!shot.blocked&&Double.isFinite(shot.accelerationG))x=Math.max(x,shot.accelerationG);return x==Double.NEGATIVE_INFINITY?Double.NaN:x;}
  private double meanA(){int n=0;double sum=0;for(Shot shot:shots)if(shot.blocked&&Double.isFinite(shot.accelerationG)){sum+=shot.accelerationG;n++;}return n==0?Double.NaN:sum/n;}
  private void updateStatistics(){
    progress.setText("PROVE: "+shots.size()+"  |  BLOCCHI: "+blockCount()+"  |  NO BLOCCO: "+noBlockCount());
    summary.setText("BLOCCHI: MIN "+fmt(minA(),3)+" g  |  MAX "+fmt(maxA(),3)+" g  |  MEDIA "+fmt(meanA(),3)+" g\n"+
      "SOGLIA: min BLOCCO "+fmt(minA(),3)+" g  |  max NO BLOCCO "+fmt(maxNoBlock(),3)+" g");
    StringBuilder h=new StringBuilder();for(Shot shot:shots)h.append("Prova ").append(shot.number).append(shot.blocked?" — BLOCCO: ":" — NO BLOCCO: ").append(fmt(shot.accelerationG,3)).append(" g\n");
    history.setText(h.length()==0?"Nessuna prova registrata":h.toString());
  }
  private void showReport(){
    if(session){Toast.makeText(this,"Premi STOP prima del report",Toast.LENGTH_SHORT).show();return;}
    ScrollView scroll=new ScrollView(this);LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(16),dp(16),dp(16),dp(16));scroll.addView(content);
    TextView title=new TextView(this);title.setText("REPORT FASTLOCK — ACCELERAZIONE");title.setTextSize(21);title.setTypeface(null,Typeface.BOLD);content.addView(title);
    TextView stats=new TextView(this);
    stats.setText("Fast Lock: "+sessionDevice+"\nPeso: "+sessionWeight+"\nProve totali: "+shots.size()+"\nBlocchi: "+blockCount()+"\nNO BLOCCO: "+noBlockCount()+"\nValori misurati: "+measuredCount()+
       "\n\nSolo BLOCCHI — minima: "+fmt(minA(),3)+" g\nSolo BLOCCHI — massima: "+fmt(maxA(),3)+" g\nSolo BLOCCHI — media: "+fmt(meanA(),3)+" g"+
       "\n\nMinima con blocco: "+fmt(minA(),3)+" g\nMassima senza blocco: "+fmt(maxNoBlock(),3)+" g"+
       (Double.isFinite(minA())&&Double.isFinite(maxNoBlock())&&maxNoBlock()>=minA()?"\nATTENZIONE: sovrapposizione fra blocchi e NO BLOCCO: soglia non univoca.":""));
    stats.setTextSize(18);stats.setPadding(0,dp(12),0,dp(12));content.addView(stats);
    content.addView(new AccelerationChart(this),new LinearLayout.LayoutParams(-1,dp(265)));
    TextView note=new TextView(this);note.setText("Grafico: verde = BLOCCO, rosso = NO BLOCCO. Tutte le prove sono conservate nel CSV, comprese le misure N.D. I valori descrivono i picchi impulsivi campionati dal MUSE, non una soglia fisica certificata.");note.setTextSize(14);content.addView(note);
    new AlertDialog.Builder(this).setView(scroll).setPositiveButton("CHIUDI",null).show();
  }
  private class AccelerationChart extends View {
    private final Paint p=new Paint(3);
    AccelerationChart(Context c){super(c);setBackgroundColor(Color.rgb(250,250,250));}
    @Override protected void onDraw(Canvas c){super.onDraw(c);
      ArrayList<Shot> valid=new ArrayList<>();for(Shot shot:shots)if(Double.isFinite(shot.accelerationG))valid.add(shot);
      float left=dp(49),right=getWidth()-dp(18),top=dp(24),bottom=getHeight()-dp(36),width=right-left,height=bottom-top;
      p.setColor(Color.GRAY);p.setTextSize(dp(12));c.drawText("Accelerazione (g)",left,dp(16),p);
      if(valid.isEmpty()){c.drawText("Nessun picco disponibile",left,top+dp(30),p);return;}
      double max=0;for(Shot shot:valid)max=Math.max(max,shot.accelerationG);max=Math.max(.1,max*1.15);
      for(int i=0;i<=4;i++){
        float y=bottom-i*height/4f;p.setColor(Color.LTGRAY);p.setStrokeWidth(dp(1));c.drawLine(left,y,right,y,p);
        p.setColor(Color.DKGRAY);c.drawText(fmt(i*max/4,2),dp(2),y+dp(4),p);
      }
      p.setColor(Color.DKGRAY);c.drawText("Numero prova",right-dp(97),getHeight()-dp(7),p);
      for(Shot shot:valid){
        float x=shots.size()==1?(left+right)/2:left+(shot.number-1)*width/(shots.size()-1);
        float y=bottom-(float)(shot.accelerationG/max)*height;
        p.setColor(shot.blocked?Color.rgb(24,147,70):Color.rgb(207,49,49));c.drawCircle(x,y,dp(4.5f),p);
        p.setColor(Color.DKGRAY);c.drawText(String.valueOf(shot.number),x-dp(5),bottom+dp(17),p);
      }
      if(Double.isFinite(minA())){
        float minY=bottom-(float)(minA()/max)*height;
        p.setColor(Color.rgb(24,147,70));p.setStrokeWidth(dp(1));c.drawLine(left,minY,right,minY,p);
      }
    }
  }
  private String csvCell(String text){return text.replace(';',',').replace('\r',' ').replace('\n',' ');}
  private void export(int type){
    if(type==SAVE_CSV&&shots.isEmpty()){Toast.makeText(this,"Nessuna prova registrata",Toast.LENGTH_SHORT).show();return;}
    if(type==SAVE_TRACE&&diagnostic.isEmpty()){Toast.makeText(this,"Nessun tracciato",Toast.LENGTH_SHORT).show();return;}
    Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);save.addCategory(Intent.CATEGORY_OPENABLE);save.setType("text/csv");
    String time=new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",Locale.ITALY).format(new Date());
    pendingName=(type==SAVE_CSV?"FastLock_accelerazione_":"FastLock_tracciato_impulsi_")+time+".csv";
    save.putExtra(Intent.EXTRA_TITLE,pendingName);
    try{startActivityForResult(save,type);}catch(Exception ex){Toast.makeText(this,"Salvataggio non disponibile: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
  }
  @Override protected void onActivityResult(int req,int result,Intent intent){super.onActivityResult(req,result,intent);
    if((req!=SAVE_CSV&&req!=SAVE_TRACE)||result!=RESULT_OK||intent==null||intent.getData()==null)return;
    try(OutputStream stream=getContentResolver().openOutputStream(intent.getData());OutputStreamWriter w=new OutputStreamWriter(stream,java.nio.charset.StandardCharsets.UTF_8)){
      w.write('\uFEFF');
      if(req==SAVE_TRACE){w.write("Campione;Tempo_nominale_s;Accelerazione_Y_riposo_compensata_g;Evento\r\n");
        for(String row:diagnostic)w.write(row+"\r\n");}
      else{
        String actualName=pendingName;
        try(android.database.Cursor cursor=getContentResolver().query(intent.getData(),new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
          if(cursor!=null&&cursor.moveToFirst())actualName=cursor.getString(0);
        }catch(Exception ignored){}
        w.write("Nome file;"+actualName.replace(';','_')+"\r\n\r\nRIEPILOGO;VALORE\r\n");
        w.write("Fast Lock / sensibilita;"+csvCell(sessionDevice)+"\r\n");
        w.write("Peso;"+csvCell(sessionWeight)+"\r\n");
        w.write("Prove totali;"+shots.size()+"\r\n");
        w.write("Blocchi confermati;"+blockCount()+"\r\n");
        w.write("NO BLOCCO;"+noBlockCount()+"\r\n");
        w.write("Picchi disponibili;"+measuredCount()+"\r\n");
        w.write("Accelerazione minima BLOCCHI (g);"+fmt(minA(),3)+"\r\n");
        w.write("Accelerazione massima BLOCCHI (g);"+fmt(maxA(),3)+"\r\n");
        w.write("Accelerazione media BLOCCHI (g);"+fmt(meanA(),3)+"\r\n");
        w.write("Minima accelerazione con BLOCCO (g);"+fmt(minA(),3)+"\r\n");
        w.write("Massima accelerazione senza BLOCCO (g);"+fmt(maxNoBlock(),3)+"\r\n\r\n");
        w.write("DATI DI TUTTE LE PROVE\r\nProva;Picco_primo_impulso_g;Esito_operatore\r\n");
        for(Shot shot:shots)w.write(shot.number+";"+fmt(shot.accelerationG,3)+";"+(shot.blocked?"BLOCCO":"NO BLOCCO")+"\r\n");
      }
      w.flush();Toast.makeText(this,"CSV salvato",Toast.LENGTH_LONG).show();
    }catch(Exception ex){Toast.makeText(this,"Errore salvataggio: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
  }
  @Override protected void onDestroy(){session=false;if(gatt!=null){gatt.disconnect();gatt.close();}super.onDestroy();}
}
