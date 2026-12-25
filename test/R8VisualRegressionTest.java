import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.gui.ModuleSettings;
import cn.sux1ng.client.gui.ClientSettingsScreen;
import cn.sux1ng.client.gui.clickgui.ClickGUI;
import cn.sux1ng.client.gui.csgo.CSGOGui;
import cn.sux1ng.client.mod.*;
import cn.sux1ng.client.mod.mods.draw.*;
import cn.sux1ng.client.mod.mods.render.*;
import cn.sux1ng.client.ui.*;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Real GUI input and GPU readback, using the existing offline world fixture (no game login). */
public class R8VisualRegressionTest {
    private static Minecraft mc;
    private static Path output;
    public static void main(String[] args) throws Exception {
        output=Paths.get(args.length==0?"render-previews":args[0]);Files.createDirectories(output);
        Pbuffer buffer=new Pbuffer(1280,800,new PixelFormat().withDepthBits(24),null,null);
        try {
            buffer.makeCurrent();
            fixture("setupFixture",new Class<?>[0]);
            fixture("prepareRealFont",new Class<?>[0]);
            mc=Minecraft.getMinecraft();mc.gameSettings.guiScale=2;
            // Drop vertex recording for preview/stress draws; the old suite tests the same uploader seam.
            field(Tessellator.getInstance(),"vboUploader").set(Tessellator.getInstance(),new WorldVertexBufferUploader());
            MeowClient.modManager=new ModManager();MeowClient.modManager.load();
            mc.thePlayer=null; // Preview login-less screens with the shipped default player skin.
            for(boolean chinese:new boolean[]{false,true}) for(String theme:ClickGUIMod.theme.getModes()) {
                ClientLanguage.setChinese(chinese);ClickGUIMod.theme.setValue(theme);
                mc.displayWidth=1280;mc.displayHeight=800;
                Window screen=new Window();mc.displayGuiScreen(screen);overlay();
                int sx=(Integer)field(screen,"x").get(screen),sy=(Integer)field(screen,"y").get(screen);
                screen.mouseClicked(sx+20,sy+53+3*29,0); // Render category: show the revised visual controls.
                screen.drawScreen(-1,-1,1);
                require(GL11.glGetError()==GL11.GL_NO_ERROR,"window draw GL error");
                screenshot("r8-window-"+theme+(chinese?"-zh":"-en"));
            }
            ClickGUIMod.theme.setValue("MeowClient");ClientLanguage.setChinese(true);
            mc.displayWidth=640;mc.displayHeight=480;
            Window compact=new Window();mc.displayGuiScreen(compact);overlay();compact.drawScreen(-1,-1,1);
            screenshot("r8-window-compact");
            require((Integer)field(compact,"x").get(compact)>=0 && (Integer)field(compact,"y").get(compact)>=0,"compact window outside viewport");
            // Searching is global; selecting a row must not toggle it as a side effect.
            int x=(Integer)field(compact,"x").get(compact),y=(Integer)field(compact,"y").get(compact);
            int side=(Integer)field(compact,"side").get(compact);
            compact.mouseClicked(x+side+30,y+23,0);
            for(char c:"JumpEffect".toCharArray()) compact.key(c,0);
            overlay();compact.drawScreen(-1,-1,1);
            Mod jump=MeowClient.modManager.getByName("JumpEffect");
            require(field(compact,"selected").get(compact)==jump,"search did not reach another category");
            compact.mouseClicked(x+side+15,y+59,0);
            require(!jump.isEnable(),"selecting a row toggled it");
            compact.mouseClicked(x+side+15,y+59,1);
            require(jump.isEnable(),"row toggle did not work");jump.setEnable(false);
            int avatarY=y+(Integer)field(compact,"h").get(compact)-27;
            compact.mouseClicked(x+side/2,avatarY,0);
            require(mc.currentScreen instanceof ClientSettingsScreen,"round avatar did not open ClientSetting");

            ClientSettingsScreen settingsScreen=new ClientSettingsScreen(compact);
            mc.displayGuiScreen(settingsScreen);overlay();settingsScreen.drawScreen(-1,-1,1);
            screenshot("r8-settings-compact");
            mc.displayWidth=1280;mc.displayHeight=800;
            ClickGUI dropdown=new ClickGUI();mc.displayGuiScreen(dropdown);overlay();dropdown.drawScreen(-1,-1,1);
            screenshot("r8-dropdown");

            // Slider capture starts inside the row and survives dragging outside; release really releases.
            ModuleSettings settings=new ModuleSettings();TrajectoriesMod trajectories=new TrajectoriesMod();
            settings.select(trajectories);settings.layout(10,10,190,210);
            double initial=trajectories.lineWidth.getValue();
            overlay();settings.draw(120,200);
            require(trajectories.lineWidth.getValue()==initial,"hover changed a number");
            // Key, bind, theme, idle bow, landing then line width.
            settings.click(35,10+52+28*3+20,0);settings.draw(199,160);settings.release();
            require(trajectories.lineWidth.getValue()>initial,"captured slider did not move");
            double released=trajectories.lineWidth.getValue();settings.draw(0,160);
            require(trajectories.lineWidth.getValue()==released,"released slider kept moving");
            settings.wheel(-120);settings.draw(-1,-1);
            double before=trajectories.lineWidth.getValue();settings.click(40,250,0);settings.draw(100,250);
            require(trajectories.lineWidth.getValue()==before,"clipped row received input");

            // Clicking away from key capture must release it before search handles typing.
            settings.click(30,15,0);settings.blur();
            require(!settings.key('x',Keyboard.KEY_X),"key capture consumed input after blur");

            // Clicking an option in an open CSGOGui ModeValue popup (Style -> Panels) must select it
            // without falling through to the overlapping Theme row underneath.
            ClickGUIMod.style.setValue("CSGO");
            mc.displayWidth=1280;mc.displayHeight=800;
            Window popupWin=new Window();mc.displayGuiScreen(popupWin);overlay();popupWin.drawScreen(-1,-1,1);
            int px=(Integer)field(popupWin,"x").get(popupWin),py=(Integer)field(popupWin,"y").get(popupWin);
            int pSide=(Integer)field(popupWin,"side").get(popupWin),pList=(Integer)field(popupWin,"listWidth").get(popupWin);
            int pStep=Math.max(16,Math.min(29,((Integer)field(popupWin,"h").get(popupWin)-99)/Category.values().length));
            popupWin.mouseClicked(px+20,py+52+Category.DRAW.ordinal()*pStep,0);
            overlay();popupWin.drawScreen(-1,-1,1);
            require(field(popupWin,"selected").get(popupWin) instanceof ClickGUIMod,"DRAW category did not select ClickGUI");
            int detailX=px+pSide+pList+14;
            // Style row is after Key(26) + Bind(26) = y + 84 + 52
            popupWin.mouseClicked(detailX+80,py+84+52+16,0);
            ModuleSettings winSettings=(ModuleSettings)field(popupWin,"settings").get(popupWin);
            require(winSettings.hasOpenMenu(),"Style click did not open ModeValue popup");
            float popX=(Float)field(winSettings,"menuX").get(winSettings),popY=(Float)field(winSettings,"menuY").get(winSettings);
            // Click first option ("Panels" / "Dropdown") directly above the Theme row
            popupWin.mouseClicked((int)(popX+24),(int)(popY+12),0);
            require(ClickGUIMod.style.is("Dropdown"),"Style popup click failed to switch to Panels/Dropdown");
            require(!winSettings.hasOpenMenu(),"Style popup click leaked through and opened Theme underneath");
            ClickGUIMod.style.setValue("CSGO");

            // With every real module listed, 320x240 still contains the entire list and editor bounds.
            mc.displayWidth=640;mc.displayHeight=480;
            Map<Mod,Boolean> enabled=new IdentityHashMap<>();
            for(Mod mod:MeowClient.modManager.getMods()) {
                enabled.put(mod,mod.isEnable());field(mod,"enable").setBoolean(mod,true);
            }
            for(boolean chinese:new boolean[]{false,true}) {
                ClientLanguage.setChinese(chinese);
                ArrayListMod array=MeowClient.modManager.getByClass(ArrayListMod.class);
                HudLayout.Bounds b=array.bounds(320,240);
                require(b.x>=0&&b.y>=0&&b.x+b.width<=320&&b.y+b.height<=240,"full list exceeds compact viewport");
                HudLayout.Bounds editor=HudLayout.originalBounds(array,320);
                require(editor.width==b.width&&editor.height==b.height,"editor and list disagree on bounds");
                overlay();array.draw();
                screenshot("r8-list-compact-"+(chinese?"zh":"en"));
            }
            for(Map.Entry<Mod,Boolean> entry:enabled.entrySet())field(entry.getKey(),"enable").setBoolean(entry.getKey(),entry.getValue());
            mc.displayWidth=1280;mc.displayHeight=800;
            ClientLanguage.setChinese(true);

            // Nested clips restore both enable state and rectangle.
            GL11.glEnable(GL11.GL_SCISSOR_TEST);GL11.glScissor(3,4,55,66);
            try(UiClip clip=new UiClip(5,5,20,20)) { DrawUtil.drawRoundedRect(0,0,40,40,9,0xFFFFFFFF); }
            IntBuffer box=BufferUtils.createIntBuffer(16);GL11.glGetInteger(GL11.GL_SCISSOR_BOX,box);
            require(box.get(0)==3&&box.get(1)==4&&box.get(2)==55&&box.get(3)==66&&GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),"clip leaked");
            GL11.glDisable(GL11.GL_SCISSOR_TEST);

            UiFont font=UiFont.get();
            String sample="MeowClient 樱花 §l柔光§r 生命 19.5";
            require(font.getStringWidth(font.trimStringToWidth(sample,75))<=75,"formatted text exceeds its measured width");
            overlay();font.drawString(sample,10,10,0xFFFFFFFF);
            require(coloredPixels()>80,"smooth font atlas rendered no text");
            int firstPageCount=((Map<?,?>)field(font,"pages").get(font)).size();
            for(int repeat=0;repeat<20;repeat++) font.drawString(sample,10,10,0xFFFFFFFF);
            require(((Map<?,?>)field(font,"pages").get(font)).size()==firstPageCount,"identical text allocated new atlas pages");
            for(int block=0;block<35;block++) {
                StringBuilder line=new StringBuilder();for(int c=0;c<70;c++) line.append((char)(0x4E00+block*70+c));
                font.drawString(line.toString(),0,0,0xFFFFFFFF);
            }
            require(((Map<?,?>)field(font,"pages").get(font)).size()<=8,"glyph texture cache is unbounded");

            // The newly added effects follow real attacks, respect Count, fade and clear on disable.
            mc.thePlayer=(net.minecraft.client.entity.EntityPlayerSP)staticField("player");mc.currentScreen=null;
            MeowClient.modManager=new ModManager();MeowClient.modManager.load();
            Entity target=(Entity)fixture("target",new Class<?>[]{double.class,double.class,double.class},0d,0d,3d);
            AtomicLong clock=new AtomicLong(1000);
            mc.displayWidth=mc.displayHeight=640;
            HitParticlesMod particles=new HitParticlesMod(clock::get);particles.count.setValue(8d);
            for(String mode:new String[]{"Petals","Stars"}) {
                particles.disable();particles.particleMode.setValue(mode);EventManager.register(particles);
                try { mc.playerController.attackEntity(mc.thePlayer,target); } finally { EventManager.unregister(particles); }
                require(((java.util.List<?>)field(particles,"motes").get(particles)).size()==8,"cosmetic attack count incorrect");
                clock.addAndGet(150);
                fixture("camera",new Class<?>[]{double.class,double.class,double.class,double.class,double.class,double.class},0d,1d,0d,0d,1d,3d);
                particles.render(1);require(coloredPixels()>8,"cosmetic effect is invisible");
                screenshot("r8-"+mode.toLowerCase(Locale.ROOT));
                clock.addAndGet(950);particles.render(1);
                require(((java.util.List<?>)field(particles,"motes").get(particles)).isEmpty(),"expired motes were retained");
            }
            particles.disable();
            require(GL11.glGetError()==GL11.GL_NO_ERROR,"R8 GL error");
            System.out.println("PASS R8: themes/languages, compact GUI, global search, toggles, slider capture, clips, atlas limits and attack particles");
        } finally { buffer.destroy(); }
    }
    private static void overlay() {
        GlStateManager.viewport(0,0,mc.displayWidth,mc.displayHeight);
        GlStateManager.clearColor(0,0,0,1);GlStateManager.depthMask(true);
        GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        ScaledResolution sr=new ScaledResolution(mc);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();
        GlStateManager.ortho(0,sr.getScaledWidth(),sr.getScaledHeight(),0,1000,3000);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();GlStateManager.translate(0,0,-2000);
        GlStateManager.disableDepth();GlStateManager.disableLighting();GlStateManager.disableCull();
        GlStateManager.enableTexture2D();GlStateManager.color(1,1,1,1);
    }
    private static void screenshot(String name) throws Exception {
        int w=mc.displayWidth,h=mc.displayHeight;
        ByteBuffer pixels=BufferUtils.createByteBuffer(w*h*4);GL11.glReadPixels(0,0,w,h,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) { int i=(y*w+x)*4;image.setRGB(x,h-y-1,(pixels.get(i)&255)<<16|(pixels.get(i+1)&255)<<8|pixels.get(i+2)&255); }
        ImageIO.write(image,"png",output.resolve(name+".png").toFile());
    }
    private static int coloredPixels() {
        ByteBuffer pixels=BufferUtils.createByteBuffer(mc.displayWidth*mc.displayHeight*4);GL11.glReadPixels(0,0,mc.displayWidth,mc.displayHeight,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        int count=0;for(int i=0;i<pixels.capacity();i+=4)if((pixels.get(i)&255)+(pixels.get(i+1)&255)+(pixels.get(i+2)&255)>50)count++;
        return count;
    }
    private static Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        Method method=R6RenderRegressionTest.class.getDeclaredMethod(name,types);method.setAccessible(true);
        return method.invoke(null,args);
    }
    private static Object staticField(String name) throws Exception { Field f=R6RenderRegressionTest.class.getDeclaredField(name);f.setAccessible(true);return f.get(null); }
    private static Field field(Object object,String name) throws Exception {
        for(Class<?> c=object.getClass();c!=null;c=c.getSuperclass())try { Field f=c.getDeclaredField(name);f.setAccessible(true);return f; }catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    private static void require(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
    private static class Window extends CSGOGui { void key(char c,int key) throws Exception { keyTyped(c,key); } }
}
