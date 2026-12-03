package com.cameron.morningdrive;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

/** A weekly planner with explicit saving and a small, guided first-run setup. */
public final class MainActivity extends Activity {
    private static final int BG=0xff11191e, PANEL=0xff1c272e, TEXT=0xffeef5f4;
    private static final int MUTED=0xffa8b9bd, ACCENT=0xff80e4cb, LINE=0xff405159, AMBER=0xffffd39a;
    private static final String[] DAYS={"Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday"};
    private static final String DOWNLOAD="https://github.com/goui12/Morning-Drive/releases/latest/download/Morning_Drive.apk";
    private Config draft;
    private boolean dirty, locationsOpen, setupOpen;
    private ScrollView scroll;
    private LinearLayout dayList, locationList, setupPanel;
    private TextView stateText, nextText, noteText, dirtyText;
    private Button defaultTimeButton, locationsHeader, setupHeader, toggleButton, skipButton, finishSetupButton;
    private Button alarmButton, overlayButton, notificationButton;
    private AlertDialog dayDialog, locationDialog, locationPicker;
    private LinearLayout tripList;
    private Switch daySwitch;
    private String selectedTripId="", editLocationId="", locationPurpose="";
    private int targetStop=-1;
    private String newTripId="";
    private boolean dayPreviouslyEnabled;
    private EditText nameInput, addressInput;
    private int editDay=-1;
    private Config.Day dayWorking;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable tick=new Runnable() {
        @Override public void run() { updateStatus(); handler.postDelayed(this,2000); }
    };
    private android.window.OnBackInvokedCallback backCallback;
    private interface DaysChosen { void use(boolean[] days); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        if(Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        draft=Config.load(this);
        dirty=state!=null&&state.getBoolean("dirty",false);
        locationsOpen=state==null?draft.locations.isEmpty():state.getBoolean("locationsOpen");
        setupOpen=state==null?!ready():state.getBoolean("setupOpen");
        if(state!=null) restoreDraft(state.getString("draft",""));
        buildScreen();
        if(Build.VERSION.SDK_INT>=33) {
            backCallback=() -> leave();
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);
        }
        if(state!=null) {
            final int savedY=state.getInt("scroll",0);
            scroll.post(() -> scroll.scrollTo(0,savedY));
            int day=state.getInt("editDay",-1);
            if(day>=0 && day<DAYS.length && state.containsKey("dayWorking")) {
                try {
                    selectedTripId=state.getString("selectedTrip","");
                    newTripId=state.getString("newTrip","");
                    dayPreviouslyEnabled=state.getBoolean("dayPreviouslyEnabled");
                    showDayEditor(day,Config.readDay(new JSONObject(state.getString("dayWorking"))));
                } catch(org.json.JSONException ignored) { showDayEditor(day,null); }
            }
            String purpose=state.getString("locationPurpose","");
            int stop=state.getInt("targetStop",-1);
            if(state.getBoolean("editingLocation")) {
                showLocationEditor(draft.findLocation(state.getString("editLocation","")),purpose,stop,
                        state.getString("editName",""),state.getString("editAddress",""));
            } else if(state.getBoolean("pickingLocation")) {
                chooseLocation(purpose,stop);
            }
        }
    }

    private void buildScreen() {
        LinearLayout outer=column(); outer.setBackgroundColor(BG);
        outer.setOnApplyWindowInsetsListener((v,insets) -> {
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                android.graphics.Insets ime=insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        scroll=new ScrollView(this); scroll.setFillViewport(true);
        outer.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout content=column(); content.setPadding(dp(20),dp(20),dp(20),dp(24));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2)); setContentView(outer);
        TextView title=text("Morning Drive",29,TEXT); title.setTypeface(Typeface.create("sans-serif-medium",0)); content.addView(title);
        add(content,text("Plan your week. We’ll open the route.",15,MUTED),4);

        LinearLayout status=card(); stateText=text("",15,ACCENT); stateText.setTypeface(Typeface.DEFAULT_BOLD); status.addView(stateText);
        nextText=text("",19,TEXT); add(status,nextText,7);
        noteText=text("",12,MUTED); add(status,noteText,6);
        finishSetupButton=button("Finish setup",false);finishSetupButton.setOnClickListener(v -> showSetup());add(status,finishSetupButton,12);
        skipButton=button("Skip next departure",false); skipButton.setOnClickListener(v -> skipNext()); add(status,skipButton,12);
        add(content,status,22);

        label(content,"USUAL DEPARTURE TIME",22);
        defaultTimeButton=button("",false); defaultTimeButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL); defaultTimeButton.setTextSize(21);
        defaultTimeButton.setOnClickListener(v -> new TimePickerDialog(this,(p,h,m) -> {
            draft.defaultHour=h; draft.defaultMinute=m; changed();
        },draft.defaultHour,draft.defaultMinute,DateFormat.is24HourFormat(this)).show());
        add(content,defaultTimeButton,8);
        add(content,text("Trips can use this time or have their own departure time.",12,MUTED),5);

        locationsHeader=button("",false); locationsHeader.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        locationsHeader.setOnClickListener(v -> {locationsOpen=!locationsOpen; refreshLocations();});
        add(content,locationsHeader,22); locationList=column(); add(content,locationList,8);

        label(content,"YOUR REPEATING WEEK",22);
        add(content,text("Tap a day to plan departure times and stops.",13,MUTED),6);
        Button assign=button("Add a stop to several days",false);
        assign.setOnClickListener(v -> chooseLocation("assign",-1)); add(content,assign,10);
        dayList=column(); add(content,dayList,4);
        dirtyText=text("",13,AMBER); add(content,dirtyText,14);
        Button save=button("Save schedule",true); save.setOnClickListener(v -> savePlan()); add(content,save,8);
        add(content,text("Repeats each week until you change it. Changes start after you save.",12,MUTED),7);

        setupHeader=button("",false); setupHeader.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        setupHeader.setOnClickListener(v -> {setupOpen=!setupOpen; updateStatus();}); add(content,setupHeader,24);
        setupPanel=column(); add(content,setupPanel,8);
        add(setupPanel,text("These settings let Morning Drive start your route on time. Tap each button once to set it up.",13,MUTED),0);
        alarmButton=button("Allow alarms & reminders",false); alarmButton.setOnClickListener(v -> {
            if(Build.VERSION.SDK_INT>=31) open(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,packageUri()));
        }); add(setupPanel,alarmButton,12);
        overlayButton=button("Allow appear on top",false); overlayButton.setOnClickListener(v -> open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,packageUri()))); add(setupPanel,overlayButton,8);
        notificationButton=button("Allow notifications",false); notificationButton.setOnClickListener(v -> {
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
            else open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        }); add(setupPanel,notificationButton,8);
        Button battery=button("Set battery to Unrestricted",false);
        battery.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("One battery setting")
            .setMessage("Tap Open settings, then Battery → Unrestricted.\n\nIf Samsung lists Morning Drive under Sleeping apps or Deep sleeping apps, remove it from that list.")
            .setNegativeButton("Close",null).setPositiveButton("Open settings",(d,w) -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri()))).show());
        add(setupPanel,battery,8);
        add(setupPanel,text("While enabled, a quiet notification keeps unlock detection ready. If the phone stays locked through two departures, unlocking opens the more recent trip. Pending trips expire at midnight.",12,MUTED),12);
        Button about=button("How it works",false); about.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Morning Drive")
            .setMessage("Your saved week repeats until changed. Each trip opens its own route in Google Maps with the stops in the order you chose. Saving or enabling applies to future departures.\n\nA restart restores your schedule after the first unlock. Disable pauses all trips and keeps your locations.\n\nUse Test navigation on a saved location to check Google Maps and its location permission. Maps may need a location fix or initial setup.\n\nForce stop prevents automation until you reopen this app. Stopping its ongoing service can interrupt unlock detection until the next scheduled trip or app launch.\n\nYour locations and schedule stay on this phone.")
            .setPositiveButton("Got it",null).show()); add(setupPanel,about,8);

        Button update=button("Check for updates",false); update.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW,Uri.parse(DOWNLOAD)))); add(content,update,16);
        toggleButton=button("Enable automation",false); toggleButton.setOnClickListener(v -> toggle()); add(content,toggleButton,22);
        TextView foot=text("Morning Drive 3.0 · Settings stay on this phone",11,MUTED); foot.setGravity(Gravity.CENTER); add(content,foot,14);
        refreshPlanner(); updateStatus();
    }

    private void refreshPlanner() {
        defaultTimeButton.setText(time(draft.defaultHour,draft.defaultMinute)+"   ›");
        defaultTimeButton.setContentDescription("Usual departure time "+time(draft.defaultHour,draft.defaultMinute)+". Change time.");
        dayList.removeAllViews();
        for(int i=0;i<7;i++) {
            final int index=i;
            Config.Day day=draft.days[i];
            LinearLayout row=card(); row.setPadding(dp(14),dp(10),dp(14),dp(10));
            LinearLayout heading=new LinearLayout(this); heading.setGravity(Gravity.CENTER_VERTICAL);
            TextView name=text(DAYS[i],16,TEXT); name.setTypeface(Typeface.DEFAULT_BOLD); heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            Switch on=new Switch(this); on.setChecked(day.enabled); on.setMinHeight(dp(48)); on.setContentDescription(DAYS[i]+" navigation");
            on.setOnCheckedChangeListener((b,checked) -> {
                if(checked && day.trips.isEmpty()) {
                    on.setChecked(false);
                    showDayEditor(index,null);
                } else if(day.enabled!=checked) {
                    day.enabled=checked; changed();
                }
            });
            heading.addView(on,new LinearLayout.LayoutParams(-2,dp(48))); row.addView(heading);
            LinearLayout details=column(); details.setPadding(0,0,0,dp(5)); details.setMinimumHeight(dp(48));
            if(!day.enabled) details.addView(text("Off",15,MUTED));
            if(day.trips.isEmpty()) add(details,text("Tap to add a trip",13,MUTED),3);
            ArrayList<Config.Trip> sorted=sortedTrips(day);
            for(Config.Trip trip:sorted) {
                add(details,text(tripTime(trip),15,day.enabled?ACCENT:MUTED),6);
                add(details,text(routeNames(trip),14,day.enabled?TEXT:MUTED),2);
            }
            StringBuilder spoken=new StringBuilder("Edit ").append(DAYS[i]);
            if(!day.enabled) spoken.append(", off");
            for(Config.Trip trip:sorted) spoken.append(", ").append(tripTime(trip)).append(", ").append(routeNames(trip));
            details.setContentDescription(spoken);
            details.setFocusable(true); details.setClickable(true); details.setOnClickListener(v -> showDayEditor(index,null));
            name.setOnClickListener(v -> showDayEditor(index,null));
            row.addView(details); add(dayList,row,9);
        }
        refreshLocations(); refreshDirty();
    }

    private void refreshLocations() {
        locationsHeader.setText((locationsOpen?"▾  ":"▸  ")+"Saved locations ("+draft.locations.size()+")");
        locationList.setVisibility(locationsOpen?View.VISIBLE:View.GONE); locationList.removeAllViews();
        if(draft.locations.isEmpty()) add(locationList,text("Add Airport, Bank, or any place you visit. You can assign days later.",13,MUTED),0);
        for(Config.Location place:draft.locations) {
            LinearLayout row=card(); row.setMinimumHeight(dp(64));
            TextView name=text(place.name+"   ›",16,ACCENT); name.setTypeface(Typeface.DEFAULT_BOLD); row.addView(name);
            add(row,text(place.address,12,MUTED),4);
            row.setFocusable(true); row.setClickable(true); row.setContentDescription(place.name+", "+place.address+". Location options.");
            row.setOnClickListener(v -> locationOptions(place)); add(locationList,row,8);
        }
        Button add=button("+ Add a location",false); add.setOnClickListener(v -> showLocationEditor(null,"",-1,null,null)); add(locationList,add,9);
    }

    private void locationOptions(Config.Location place) {
        new AlertDialog.Builder(this).setTitle(place.name).setItems(new String[]{"Add as a stop on several days","Edit name or address","Test navigation","Remove location"},(d,which) -> {
            if(which==0)assignLocation(place);
            if(which==1)showLocationEditor(place,"",-1,null,null);
            if(which==2)Navigator.test(this,Collections.singletonList(place.address));
            if(which==3)removeLocation(place);
        }).setNegativeButton("Close",null).show();
    }

    private void showLocationEditor(Config.Location existing,String purpose,int stop,String restoredName,String restoredAddress) {
        String id=existing==null?"":existing.id;
        editLocationId=id; locationPurpose=purpose; targetStop=stop;
        LinearLayout body=dialogColumn();
        label(body,"LOCATION NAME",0); nameInput=input("e.g. Office",false);
        nameInput.setText(restoredName!=null?restoredName:existing==null?"":existing.name); add(body,nameInput,6);
        label(body,"FULL ADDRESS",16); addressInput=input("Street, city, state",true);
        addressInput.setText(restoredAddress!=null?restoredAddress:existing==null?"":existing.address); add(body,addressInput,6);
        Runnable cancel=() -> {
            if("trip".equals(purpose) && !draft.locations.isEmpty()) chooseLocation(purpose,stop);
            else cancelNewTrip(purpose);
        };
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(existing==null?"Add a location":"Edit location").setView(wrap(body))
                .setNegativeButton("Cancel",(d,w) -> cancel.run()).setPositiveButton(existing==null?"Add":"Done",null).create();
        dialog.setOnCancelListener(d -> cancel.run());
        locationDialog=dialog;
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name=nameInput.getText().toString().trim(),address=addressInput.getText().toString().trim();
            if(name.isEmpty()){nameInput.setError("Enter a short name");return;}
            if(address.isEmpty()){addressInput.setError("Enter the full address");return;}
            for(Config.Location p:draft.locations) if(!p.id.equals(id)&&p.name.equalsIgnoreCase(name)){nameInput.setError("That name is already saved");return;}
            Config.Location chosen=existing;
            if(chosen==null){chosen=new Config.Location(UUID.randomUUID().toString(),name,address);draft.locations.add(chosen);}
            else {chosen.name=name; chosen.address=address;}
            dialog.dismiss(); locationsOpen=true; changed();
            useLocation(chosen,purpose,stop);
        }));
        dialog.setOnDismissListener(d -> {
            if(locationDialog==dialog) {locationDialog=null; nameInput=null; addressInput=null;}
        });
        dialog.show();
    }

    private void removeLocation(Config.Location place) {
        int uses=0;
        for(Config.Day day:draft.days)
            for(Config.Trip trip:day.trips)
                if(trip.stops.contains(place.id)) uses++;
        String message=uses==0?"Remove this saved location?":
                "This removes "+place.name+" from "+uses+(uses==1?" trip.":" trips.")+" Trips left without stops will be removed. Tap Save schedule to apply.";
        new AlertDialog.Builder(this).setTitle("Remove "+place.name+"?").setMessage(message).setNegativeButton("Cancel",null)
                .setPositiveButton("Remove",(d,w) -> {
                    draft.locations.remove(place);
                    for(Config.Day day:draft.days) {
                        for(Iterator<Config.Trip> it=day.trips.iterator(); it.hasNext();) {
                            Config.Trip trip=it.next();
                            trip.stops.removeAll(Collections.singleton(place.id));
                            if(trip.stops.isEmpty()) it.remove();
                        }
                        if(day.trips.isEmpty()) day.enabled=false;
                    }
                    changed();
                }).show();
    }

    private void chooseLocation(String purpose,int stop) {
        locationPurpose=purpose; targetStop=stop;
        if(draft.locations.isEmpty()) {showLocationEditor(null,purpose,stop,null,null);return;}
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Choose a saved location").setAdapter(new BaseAdapter(){
            @Override public int getCount(){return draft.locations.size();}
            @Override public Object getItem(int p){return draft.locations.get(p);}
            @Override public long getItemId(int p){return p;}
            @Override public View getView(int p,View recycled,ViewGroup parent){
                Config.Location place=draft.locations.get(p); LinearLayout row=column();row.setPadding(dp(22),dp(14),dp(22),dp(14));row.setMinimumHeight(dp(64));
                TextView name=text(place.name,17,TEXT);name.setTypeface(Typeface.DEFAULT_BOLD);row.addView(name);add(row,text(place.address,12,MUTED),4);return row;
            }
        },(d,index) -> useLocation(draft.locations.get(index),purpose,stop)).setNegativeButton("Cancel",(d,w) -> cancelNewTrip(purpose))
                .setNeutralButton("New location",(d,w) -> showLocationEditor(null,purpose,stop,null,null)).create();
        locationPicker=dialog;
        dialog.setOnCancelListener(d -> cancelNewTrip(purpose));
        dialog.setOnDismissListener(d -> {if(locationPicker==dialog) locationPicker=null;});
        dialog.show();
    }

    private void cancelNewTrip(String purpose) {
        if(!"trip".equals(purpose) || newTripId.isEmpty() || dayWorking==null) return;
        dayWorking.trips.removeIf(trip -> trip.id.equals(newTripId) && trip.stops.isEmpty());
        daySwitch.setChecked(dayPreviouslyEnabled);
        newTripId=""; selectedTripId="";
        refreshTripList();
    }

    private void useLocation(Config.Location place,String purpose,int stop) {
        if("assign".equals(purpose)) { assignLocation(place); return; }
        if(!"trip".equals(purpose) || dayWorking==null) return;
        for(Config.Trip trip:dayWorking.trips) {
            if(!trip.id.equals(selectedTripId)) continue;
            if(stop<0) trip.stops.add(place.id);
            else trip.stops.set(stop,place.id);
            newTripId="";
            refreshTripList();
            return;
        }
    }

    private void assignLocation(Config.Location place) {
        new AlertDialog.Builder(this).setTitle("Add "+place.name+" at "+time(draft.defaultHour,draft.defaultMinute))
                .setItems(new String[]{"Choose days…","All enabled days"},(d,which) -> {
                    if(which==0) {
                        chooseDays("Append stop to the usual-time trip",new boolean[7],selected -> addUsualStop(place,selected));
                    } else {
                        boolean[] enabled=new boolean[7];
                        for(int i=0;i<enabled.length;i++) enabled[i]=draft.days[i].enabled;
                        addUsualStop(place,enabled);
                    }
                }).setNegativeButton("Cancel",null).show();
    }

    private void addUsualStop(Config.Location place,boolean[] selected) {
        Config.Day[] edits=new Config.Day[DAYS.length];
        boolean any=false;
        for(int i=0;i<selected.length;i++) {
            if(!selected[i]) continue;
            any=true;
            Config.Day day=new Config.Day(draft.days[i]);
            Config.Trip usual=null;
            for(Config.Trip trip:day.trips) {
                if(clockMinutes(trip)==draft.defaultHour*60+draft.defaultMinute) {usual=trip;break;}
            }
            if(usual==null) {
                usual=new Config.Trip();
                day.trips.add(usual);
            }
            if(usual.stops.isEmpty() || !place.id.equals(usual.stops.get(usual.stops.size()-1))) usual.stops.add(place.id);
            day.enabled=true;
            String error=draft.dayValidationError(i,day);
            if(error!=null) {toast(error);return;}
            edits[i]=day;
        }
        if(!any){toast("Turn on a day first, or choose specific days.");return;}
        for(int i=0;i<edits.length;i++) if(edits[i]!=null) draft.days[i]=edits[i];
        changed();
    }

    private void chooseDays(String title,boolean[] initial,DaysChosen action) {
        boolean[] selected=initial.clone();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setMultiChoiceItems(DAYS,selected,(d,w,on) -> selected[w]=on)
            .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            boolean any=false;for(boolean x:selected)any|=x;
            if(!any){toast("Choose at least one day.");return;}
            dialog.dismiss();action.use(selected);
        }));dialog.show();
    }

    private int clockMinutes(Config.Trip trip) {
        return trip.customTime?trip.hour*60+trip.minute:draft.defaultHour*60+draft.defaultMinute;
    }

    private String tripTime(Config.Trip trip) {
        int minutes=clockMinutes(trip);
        return time(minutes/60,minutes%60);
    }

    private ArrayList<Config.Trip> sortedTrips(Config.Day day) {
        ArrayList<Config.Trip> trips=new ArrayList<>(day.trips);
        trips.sort((first,second) -> Integer.compare(clockMinutes(first),clockMinutes(second)));
        return trips;
    }

    private String routeNames(Config.Trip trip) {
        if(trip.stops.isEmpty()) return "Choose the first stop";
        StringBuilder result=new StringBuilder();
        for(String id:trip.stops) {
            Config.Location place=draft.findLocation(id);
            if(result.length()>0) result.append(" → ");
            result.append(place==null?"Missing location":place.name);
        }
        return result.toString();
    }

    private void showDayEditor(int index,Config.Day restored) {
        editDay=index;
        dayWorking=new Config.Day(restored==null?draft.days[index]:restored);
        if(restored==null) {selectedTripId=""; newTripId="";}
        LinearLayout body=dialogColumn();
        daySwitch=new Switch(this); daySwitch.setText("Navigate on "+DAYS[index]);
        daySwitch.setTextColor(TEXT); daySwitch.setTextSize(16); daySwitch.setMinHeight(dp(48));
        daySwitch.setChecked(dayWorking.enabled);
        daySwitch.setOnCheckedChangeListener((b,checked) -> dayWorking.enabled=checked);
        body.addView(daySwitch);
        tripList=column(); add(body,tripList,10);
        Button newTrip=button("+ Add trip",true);
        newTrip.setOnClickListener(v -> addTrip()); add(body,newTrip,14);
        Button copy=button("Copy this day to…",false);add(body,copy,8);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(DAYS[index]).setView(wrap(body))
                .setNegativeButton("Cancel",null).setPositiveButton("Done",null).create();
        dayDialog=dialog;
        copy.setOnClickListener(v -> {
            if(!checkDay()) return;
            chooseDays("Replace selected days with "+DAYS[index]+"’s plan?",new boolean[7],selected -> {
                for(int i=0;i<selected.length;i++) {
                    if(!selected[i] || i==index) continue;
                    Config.Day target=new Config.Day(dayWorking);
                    for(Config.Trip trip:target.trips) trip.id=UUID.randomUUID().toString();
                    draft.days[i]=target;
                }
                draft.days[index]=dayWorking;
                dialog.dismiss(); changed();
            });
        });
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if(!checkDay()) return;
            draft.days[index]=dayWorking;
            dialog.dismiss(); changed();
        }));
        dialog.setOnDismissListener(d -> {
            if(dayDialog==dialog) {
                dayDialog=null; editDay=-1; dayWorking=null; selectedTripId=""; newTripId="";
            }
        });
        refreshTripList();
        dialog.show();
    }

    private boolean checkDay() {
        String error=draft.dayValidationError(editDay,dayWorking);
        if(error!=null) toast(error);
        return error==null;
    }

    private void addTrip() {
        if(dayWorking.trips.isEmpty()) {
            createTrip(false,draft.defaultHour,draft.defaultMinute);
            return;
        }
        int lastTime=0;
        for(Config.Trip trip:dayWorking.trips) lastTime=Math.max(lastTime,clockMinutes(trip));
        int suggested=(lastTime+60)%(24*60);
        new TimePickerDialog(this,(picker,hour,minute) -> {
            for(Config.Trip existing:dayWorking.trips) if(clockMinutes(existing)==hour*60+minute) {
                toast("There’s already a trip at "+time(hour,minute)+". Tap it to add another stop.");
                return;
            }
            createTrip(true,hour,minute);
        },suggested/60,suggested%60,DateFormat.is24HourFormat(this)).show();
    }

    private void createTrip(boolean custom,int hour,int minute) {
        Config.Trip trip=new Config.Trip();
        trip.customTime=custom; trip.hour=hour; trip.minute=minute;
        newTripId=trip.id; dayPreviouslyEnabled=dayWorking.enabled;
        if(dayWorking.trips.isEmpty()) daySwitch.setChecked(true);
        dayWorking.trips.add(trip); selectedTripId=trip.id;
        refreshTripList();
        chooseLocation("trip",-1);
    }

    private void refreshTripList() {
        tripList.removeAllViews();
        if(dayWorking.trips.isEmpty()) {
            tripList.addView(text("Add a trip, then choose its stops in driving order.",14,MUTED));
            return;
        }
        for(Config.Trip trip:sortedTrips(dayWorking)) {
            boolean expanded=trip.id.equals(selectedTripId);
            Button summary=button(tripTime(trip)+(trip.customTime?"":" · Usual time")+"   "+(expanded?"▾":"▸")+"\n"+routeNames(trip),false);
            summary.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            summary.setOnClickListener(v -> { selectedTripId=expanded?"":trip.id; refreshTripList(); });
            add(tripList,summary,8);
            if(expanded) renderTrip(trip);
        }
    }

    private void renderTrip(Config.Trip trip) {
        LinearLayout panel=column(); panel.setPadding(dp(8),dp(8),dp(8),dp(12));
        add(tripList,panel,0);
        Button departure=button("Departure · "+tripTime(trip),false);
        departure.setOnClickListener(v -> changeTripTime(trip)); add(panel,departure,0);
        label(panel,"STOPS IN DRIVING ORDER",14);
        if(!trip.stops.isEmpty()) add(panel,text("Tap a stop to change, move or remove it.",12,MUTED),4);
        for(int i=0;i<trip.stops.size();i++) {
            final int stop=i;
            Config.Location place=draft.findLocation(trip.stops.get(i));
            String name=place==null?"Missing location":place.name;
            String address=place==null?"":place.address;
            Button stopButton=button((i+1)+". "+name+(i==trip.stops.size()-1?" · Destination":"")+"\n"+address,false);
            stopButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            stopButton.setOnClickListener(v -> stopOptions(trip,stop,name));
            add(panel,stopButton,5);
        }
        Button addStop=button("+ Add stop",false);
        addStop.setEnabled(trip.stops.size()<Config.MAX_STOPS);
        if(!addStop.isEnabled()) addStop.setText("Maximum "+Config.MAX_STOPS+" stops");
        addStop.setOnClickListener(v -> chooseLocation("trip",-1)); add(panel,addStop,7);
        if(!trip.stops.isEmpty()) {
            Button test=button("Test route in Maps",false);
            test.setOnClickListener(v -> {
                ArrayList<String> addresses=new ArrayList<>();
                for(String id:trip.stops) {
                    Config.Location place=draft.findLocation(id);
                    if(place==null) {toast("Choose a saved location for each stop.");return;}
                    addresses.add(place.address);
                }
                Navigator.test(this,addresses);
            }); add(panel,test,7);
        }
        Button remove=button("Remove trip",false);
        remove.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Remove the "+tripTime(trip)+" trip?")
                .setMessage(routeNames(trip)).setNegativeButton("Keep trip",null).setPositiveButton("Remove",(d,w) -> {
                    dayWorking.trips.remove(trip); selectedTripId="";
                    if(dayWorking.trips.isEmpty()) daySwitch.setChecked(false);
                    refreshTripList();
                }).show());
        add(panel,remove,7);
    }

    private void changeTripTime(Config.Trip trip) {
        String usual="Use usual time · "+time(draft.defaultHour,draft.defaultMinute);
        String[] options={"Set a departure time…",usual};
        new AlertDialog.Builder(this).setTitle("Departure time").setItems(options,(d,which) -> {
            if(which==1) {trip.customTime=false; refreshTripList();return;}
            int initial=clockMinutes(trip);
            new TimePickerDialog(this,(picker,h,m) -> {
                trip.customTime=true; trip.hour=h; trip.minute=m; refreshTripList();
            },initial/60,initial%60,DateFormat.is24HourFormat(this)).show();
        }).setNegativeButton("Cancel",null).show();
    }

    private void stopOptions(Config.Trip trip,int stop,String name) {
        ArrayList<String> labels=new ArrayList<>();
        ArrayList<Runnable> actions=new ArrayList<>();
        labels.add("Change location");
        actions.add(() -> chooseLocation("trip",stop));
        if(stop>0) {
            labels.add("Move earlier");
            actions.add(() -> Collections.swap(trip.stops,stop,stop-1));
        }
        if(stop+1<trip.stops.size()) {
            labels.add("Move later");
            actions.add(() -> Collections.swap(trip.stops,stop,stop+1));
        }
        labels.add("Remove stop");
        actions.add(() -> trip.stops.remove(stop));
        new AlertDialog.Builder(this).setTitle((stop+1)+". "+name).setItems(labels.toArray(new String[0]),(d,which) -> {
            actions.get(which).run();
            refreshTripList();
        }).setNegativeButton("Cancel",null).show();
    }

    private void savePlan() {
        try {
            Config.save(this,draft,ready());
            Engine.refresh(this);
            if(Config.load(this).enabled)MonitorService.start(this);else MonitorService.stop(this);
            draft=Config.load(this);dirty=false;refreshPlanner();updateStatus();
            if(draft.valid()&&!ready()){showSetup();toast("Saved. Finish setup, then tap Enable automation.");}
            else toast(draft.enabled?"Schedule saved. Your week repeats automatically.":"Saved. All days are off.");
        } catch(IllegalArgumentException|IllegalStateException e) {new AlertDialog.Builder(this).setTitle("Unable to save").setMessage(e.getMessage()).setPositiveButton("OK",null).show();}
    }
    private void toggle() {
        Config live=Config.load(this);
        if(live.enabled) {
            Config.setEnabled(this,false);Engine.refresh(this);MonitorService.stop(this);updateStatus();toast("Automation paused. Your week is saved.");return;
        }
        if(!live.valid()){toast(dirty?"Save your schedule first.":"Add a trip to a day, then save.");return;}
        if(!ready()){showSetup();toast("Complete the setup buttons, then tap Enable automation.");return;}
        if(dirty)new AlertDialog.Builder(this).setTitle("Enable the saved schedule?")
            .setMessage("Your unsaved edits will stay on screen. Enable uses the schedule you last saved.")
            .setNegativeButton("Cancel",null).setPositiveButton("Enable saved schedule",(d,w) -> enableSaved()).show();
        else enableSaved();
    }
    private void showSetup(){setupOpen=true;updateStatus();scroll.post(() -> scroll.smoothScrollTo(0,Math.max(0,setupHeader.getTop()-dp(12))));}
    private void enableSaved(){Config.setEnabled(this,true);Engine.refresh(this);MonitorService.start(this);updateStatus();}
    private void skipNext() {
        if(Engine.hasSkip(this)){Engine.clearSkip(this);Engine.refresh(this);if(Config.load(this).enabled)MonitorService.start(this);updateStatus();return;}
        new AlertDialog.Builder(this).setTitle("Skip the next departure?").setMessage(Engine.nextSummary(this)+"\n\nYour repeating week stays the same.")
            .setNegativeButton("Keep it",null).setPositiveButton("Skip once",(d,w) -> {
                Engine.skipNext(this);Engine.refresh(this);if(Config.load(this).enabled)MonitorService.start(this);updateStatus();
            }).show();
    }
    private void changed(){dirty=true;refreshPlanner();updateStatus();}
    private void refreshDirty(){dirtyText.setText(dirty?"● Unsaved changes":"Your saved schedule repeats every week.");dirtyText.setTextColor(dirty?AMBER:MUTED);}
    private void updateStatus() {
        if(stateText==null)return;
        Config live=Config.load(this);boolean ready=ready();
        stateText.setText(!live.valid()?"PLAN YOUR WEEK":!live.enabled?"AUTOMATION PAUSED":ready?"AUTOMATION ENABLED":"SETUP NEEDS ATTENTION");
        stateText.setTextColor(live.enabled&&ready?ACCENT:MUTED);
        nextText.setText(!live.valid()?"Add locations, then choose your days.":!live.enabled?"Your saved week is ready when you are.":Engine.nextSummary(this));
        noteText.setText(live.enabled?(live.status==null?"":live.status):!ready?"Complete one-time setup below to enable navigation.":"Tap Enable automation to use your saved schedule.");
        finishSetupButton.setVisibility(ready?View.GONE:View.VISIBLE);
        boolean skipped=Engine.hasSkip(this);skipButton.setText(skipped?"Undo skipped departure":"Skip next departure");
        skipButton.setVisibility(live.enabled&&live.valid()?View.VISIBLE:View.GONE);
        toggleButton.setText(live.enabled?"Disable automation":"Enable automation");
        setupHeader.setText((setupOpen?"▾  ":"▸  ")+(ready?"One-time setup · Ready":"One-time setup · Finish setup"));
        setupPanel.setVisibility(setupOpen?View.VISIBLE:View.GONE);
        permissionButton(alarmButton,Engine.canSchedule(this),"Alarms & reminders");
        permissionButton(overlayButton,Settings.canDrawOverlays(this),"Appear on top");
        permissionButton(notificationButton,notificationsAllowed(),"Notifications");
        refreshDirty();
    }
    private void permissionButton(Button button,boolean allowed,String label){button.setText(allowed?"✓  "+label+" allowed":"Allow "+label.toLowerCase(Locale.ROOT));button.setTextColor(allowed?ACCENT:TEXT);button.setEnabled(!allowed);}
    private boolean notificationsAllowed(){NotificationManager nm=getSystemService(NotificationManager.class);return nm.areNotificationsEnabled()&&(Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED);}
    private boolean ready(){return Engine.canSchedule(this)&&Settings.canDrawOverlays(this)&&notificationsAllowed();}
    @Override protected void onResume(){super.onResume();if(draft==null)return;Config live=Config.load(this);if(live.enabled&&live.valid()&&ready()){Engine.refresh(this);MonitorService.start(this);}updateStatus();handler.removeCallbacks(tick);handler.postDelayed(tick,2000);}
    @Override protected void onPause(){handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){if(Build.VERSION.SDK_INT>=33&&backCallback!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);super.onDestroy();}
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grants){super.onRequestPermissionsResult(requestCode,permissions,grants);updateStatus();}
    @Override public void onBackPressed(){leave();}
    private void leave(){if(!dirty){finish();return;}new AlertDialog.Builder(this).setTitle("Leave without saving?").setMessage("Your last saved schedule will keep running. These edits have not been applied.").setNegativeButton("Keep editing",null).setPositiveButton("Discard edits",(d,w) -> finish()).show();}

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("draft",serializeDraft());out.putBoolean("dirty",dirty);out.putBoolean("locationsOpen",locationsOpen);out.putBoolean("setupOpen",setupOpen);out.putInt("scroll",scroll.getScrollY());
        if(dayDialog!=null && dayWorking!=null) {
            out.putInt("editDay",editDay);
            out.putString("selectedTrip",selectedTripId);
            out.putString("newTrip",newTripId);
            out.putBoolean("dayPreviouslyEnabled",dayPreviouslyEnabled);
            try { out.putString("dayWorking",Config.dayJson(dayWorking).toString()); }
            catch(org.json.JSONException e) { throw new IllegalStateException(e); }
        }
        out.putString("locationPurpose",locationPurpose); out.putInt("targetStop",targetStop);
        out.putBoolean("pickingLocation",locationPicker!=null);
        if(locationDialog!=null) {
            out.putBoolean("editingLocation",true); out.putString("editLocation",editLocationId);
            out.putString("editName",nameInput.getText().toString()); out.putString("editAddress",addressInput.getText().toString());
        }
        super.onSaveInstanceState(out);
    }
    private String serializeDraft(){
        try {JSONObject value=new JSONObject();value.put("hour",draft.defaultHour);value.put("minute",draft.defaultMinute);JSONArray places=new JSONArray();
            for(Config.Location p:draft.locations)places.put(new JSONObject().put("id",p.id).put("name",p.name).put("address",p.address));value.put("locations",places);
            JSONArray days=new JSONArray();for(Config.Day day:draft.days)days.put(Config.dayJson(day));value.put("days",days);return value.toString();
        }catch(Exception e){return "";}
    }
    private void restoreDraft(String raw){
        if(raw.isEmpty())return;
        try {JSONObject value=new JSONObject(raw);Config restored=Config.load(this);restored.defaultHour=value.getInt("hour");restored.defaultMinute=value.getInt("minute");restored.locations.clear();
            JSONArray places=value.getJSONArray("locations");for(int i=0;i<places.length();i++){JSONObject p=places.getJSONObject(i);restored.locations.add(new Config.Location(p.getString("id"),p.getString("name"),p.getString("address")));}
            JSONArray days=value.getJSONArray("days");if(days.length()!=7)return;for(int i=0;i<7;i++)restored.days[i]=Config.readDay(days.getJSONObject(i));draft=restored;
        }catch(Exception ignored){dirty=false;}
    }

    private Uri packageUri(){return Uri.parse("package:"+getPackageName());}
    private void open(Intent i){try{startActivity(i);}catch(ActivityNotFoundException|SecurityException e){toast("Open your phone’s Settings or browser to continue.");}}
    private String time(int h,int m){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,h);c.set(Calendar.MINUTE,m);return DateFormat.getTimeFormat(this).format(c.getTime());}
    private void toast(String s){android.widget.Toast.makeText(this,s,android.widget.Toast.LENGTH_LONG).show();}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout card(){LinearLayout l=column();l.setPadding(dp(16),dp(14),dp(16),dp(14));l.setBackground(shape(PANEL,0,13));return l;}
    private LinearLayout dialogColumn(){LinearLayout l=column();l.setPadding(dp(22),dp(8),dp(22),dp(12));return l;}
    private ScrollView wrap(View v){ScrollView s=new ScrollView(this);s.addView(v,new ScrollView.LayoutParams(-1,-2));return s;}
    private TextView text(String value,int size,int color){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(2),1f);return t;}
    private void label(LinearLayout parent,String value,int top){TextView t=text(value,11,MUTED);t.setLetterSpacing(.1f);t.setTypeface(Typeface.DEFAULT_BOLD);add(parent,t,top);}
    private Button button(String value,boolean primary){Button b=new Button(this);b.setText(value);b.setAllCaps(false);b.setTextSize(15);b.setTypeface(Typeface.create("sans-serif-medium",0));b.setTextColor(primary?BG:TEXT);b.setMinHeight(dp(50));b.setMinimumHeight(dp(50));b.setPadding(dp(14),dp(11),dp(14),dp(11));b.setBackground(shape(primary?ACCENT:PANEL,primary?0:LINE,10));return b;}
    private EditText input(String hint,boolean address){EditText e=new EditText(this);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setTextSize(16);e.setMinHeight(dp(54));e.setPadding(dp(12),dp(12),dp(12),dp(12));e.setInputType(InputType.TYPE_CLASS_TEXT|(address?InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS:InputType.TYPE_TEXT_FLAG_CAP_WORDS));e.setSingleLine(!address);e.setMaxLines(address?4:1);e.setBackground(shape(PANEL,LINE,8));return e;}
    private GradientDrawable shape(int fill,int border,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private void add(LinearLayout parent,View v,int top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(v,p);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
}
