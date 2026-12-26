package cs;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
@Mod(value="craftshare",dist=Dist.CLIENT)
public class CraftShare {
  public CraftShare(ModContainer c){c.registerExtensionPoint(IConfigScreenFactory.class,(IConfigScreenFactory)(mod,parent)->new Dash(parent));}
}
