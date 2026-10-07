package cn.sux1ng.client.gui;

import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.*;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.*;
import org.lwjgl.input.Keyboard;
import java.util.*;

/** One row layout drives rendering, clipping, hit testing and slider capture. */
public final class ModuleSettings {
    private Mod mod;
    private int x,y,width,height,scroll;
    private NumberValue slider;
    private TextValue text;
    private boolean binding;
    private final List<Row> rows=new ArrayList<>();
    public void select(Mod next) {
        if(mod==next) return;
        mod=next;scroll=0;slider=null;text=null;binding=false;
    }
    public void layout(int x,int y,int width,int height) {
        this.x=x;this.y=y;this.width=width;this.height=height;
        rows.clear();
        if(mod==null) return;
        rows.add(new Row(null,0,26,0)); rows.add(new Row(null,26,26,0));
        int top=52;
        for(Value<?> value:mod.getValues()) top=append(value,top,0);
        scroll=Math.max(0,Math.min(scroll,Math.max(0,top-height)));
    }
    private int append(Value<?> value,int top,int depth) {
        if(!value.isVisible()) return top;
        int h=value instanceof ValueGroup?24:value instanceof BooleanValue?28:38;
        rows.add(new Row(value,top,h,depth)); top+=h;
        if(value instanceof ValueGroup) for(Value<?> child:((ValueGroup)value).getChildren()) top=append(child,top,depth+1);
        return top;
    }
    public void wheel(int delta) {
        if(delta!=0) { scroll-=Integer.signum(delta)*30;layout(x,y,width,height); }
    }
    public void draw(int mx,int my) {
        if(mod==null) return;
        if(slider!=null) updateSlider(mx);
        MeowTheme.Palette p=MeowTheme.current(); UiFont font=UiFont.get();
        try(UiClip clip=new UiClip(x,y,width,height)) {
            for(int i=0;i<rows.size();i++) {
                Row row=rows.get(i); int top=y+row.top-scroll,left=x+row.depth*5,w=width-row.depth*5-7;
                if(top+row.height<y || top>=y+height) continue;
                Value<?> value=row.value;
                if(value instanceof ValueGroup) {
                    font.drawString(ClientLanguage.value(value),left+4,top+8,p.secondary);
                    continue;
                }
                boolean hover=mx>=left&&mx<left+w&&my>=Math.max(y,top)&&my<Math.min(y+height,top+row.height-3);
                DrawUtil.drawRoundedRect(left,top,w,row.height-3,6,hover?p.hover:p.card);
                if(i<2) {
                    String label=ClientLanguage.ui(i==0?"Key":"Bind");
                    String result=i==0?(binding?ClientLanguage.ui("Press key..."):mod.getKey()==0?ClientLanguage.ui("None"):Keyboard.getKeyName(mod.getKey()))
                            :ClientLanguage.bindMode(mod.getBindMode());
                    font.drawString(font.trimStringToWidth(label,w/2-8),left+7,top+8,p.muted);
                    font.drawString(font.trimStringToWidth(result,w/2-8),left+w/2,top+8,p.text);
                } else if(value instanceof BooleanValue) {
                    font.drawString(font.trimStringToWidth(ClientLanguage.value(value),w-44),left+7,top+9,p.text);
                    MeowTheme.toggle(left+w-31,top+7,((BooleanValue)value).getValue());
                } else {
                    font.drawString(font.trimStringToWidth(ClientLanguage.value(value),w-14),left+7,top+5,p.muted);
                    if(value instanceof NumberValue) {
                        NumberValue n=(NumberValue)value;
                        String number=number(n.getValue()); int labelW=font.getStringWidth(number);
                        int trackW=Math.max(12,w-61);
                        double range=n.getMax()-n.getMin(),t=range==0?0:(n.getValue()-n.getMin())/range;
                        MeowTheme.progress(left+8,top+24,trackW,3,t,p.accent);
                        DrawUtil.drawCircle(left+8+trackW*t,top+25.5,3,p.accent);
                        font.drawString(number,left+w-labelW-7,top+20,p.text);
                    } else if(value instanceof ModeValue) {
                        font.drawString(font.trimStringToWidth(ClientLanguage.mode((ModeValue)value),w-25),left+7,top+20,p.accent);
                        ClientIcons.chevron(left+w-10,top+24,true,p.muted);
                    } else if(value instanceof ColorValue) {
                        ColorValue c=(ColorValue)value;
                        font.drawString("#"+c.getHexCode(),left+7,top+20,p.text);
                        DrawUtil.drawRoundedRect(left+w-24,top+19,16,10,4,c.getRGB());
                    } else if(value instanceof TextValue) {
                        font.drawString(font.trimStringToWidth(((TextValue)value).getValue()+(text==value?"|":""),w-14),left+7,top+20,p.text);
                    }
                }
            }
        }
        MeowTheme.scrollbar(x+width-2,y,height,contentHeight(),scroll);
    }
    public void click(int mx,int my,int button) {
        slider=null;text=null;binding=false;
        if(mod==null || mx<x || mx>=x+width || my<y || my>=y+height) return;
        for(int i=0;i<rows.size();i++) {
            Row row=rows.get(i);
            if(my<y+row.top-scroll || my>=y+row.top-scroll+row.height-3) continue;
            Value<?> value=row.value;
            if(i==0&&button==0) binding=true;
            else if(i==1&&button==0) mod.setBindMode(Mod.BindMode.values()[(mod.getBindMode().ordinal()+1)%Mod.BindMode.values().length]);
            else if(value instanceof BooleanValue&&button==0) ((BooleanValue)value).setValue(!((BooleanValue)value).getValue());
            else if(value instanceof ModeValue&&button==0) ((ModeValue)value).cycle();
            else if(value instanceof NumberValue&&button==0) { slider=(NumberValue)value;updateSlider(mx); }
            else if(value instanceof TextValue&&button==0) text=(TextValue)value;
            else if(value instanceof ColorValue) {
                ColorValue c=(ColorValue)value;
                if(button==0&&Keyboard.isCreated()&&(Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)||Keyboard.isKeyDown(Keyboard.KEY_RSHIFT))) c.setAlpha((c.getAlpha()+32)%256);
                else if(button==0) c.setHue((c.getHue()+.05f)%1);
                else if(button==1) c.setSaturation(c.getSaturation()>=.9f?.3f:c.getSaturation()+.2f);
                else if(button==2) c.setBrightness(c.getBrightness()>=.9f?.3f:c.getBrightness()+.2f);
            }
            return;
        }
    }
    private void updateSlider(int mx) {
        for(Row row:rows) if(row.value==slider) {
            int w=width-row.depth*5-7;
            int trackW=Math.max(12,w-61);
            double t=Math.max(0,Math.min(1,(mx-(x+row.depth*5+8))/(double)trackW));
            slider.setValue(slider.getMin()+t*(slider.getMax()-slider.getMin())); return;
        }
        slider=null;
    }
    public void release() { slider=null; }
    public void blur() { slider=null;text=null;binding=false; }
    public boolean key(char c,int code) {
        if(binding) {
            if(code!=Keyboard.KEY_ESCAPE) mod.setKey(code==Keyboard.KEY_DELETE||code==Keyboard.KEY_BACK?0:code);
            binding=false;return true;
        }
        if(text==null) return false;
        if(code==Keyboard.KEY_ESCAPE||code==Keyboard.KEY_RETURN) text=null;
        else if(code==Keyboard.KEY_BACK) { String s=text.getValue();if(!s.isEmpty())text.setValue(s.substring(0,s.length()-1)); }
        else if(c>=32&&c!=127&&text.getValue().length()<80) text.setValue(text.getValue()+c);
        return true;
    }
    private int contentHeight() { return rows.isEmpty()?0:rows.get(rows.size()-1).top+rows.get(rows.size()-1).height; }
    private static String number(double value) { return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
    private static final class Row {
        final Value<?> value;final int top,height,depth;
        Row(Value<?> value,int top,int height,int depth) { this.value=value;this.top=top;this.height=height;this.depth=depth; }
    }
}
