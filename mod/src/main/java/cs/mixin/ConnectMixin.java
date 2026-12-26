package cs.mixin;
import cs.Host;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectScreen.class)
public class ConnectMixin {
  @Inject(method="startConnecting",at=@At("HEAD"),cancellable=true)
  private static void cs(Screen parent,Minecraft mc,ServerAddress addr,ServerData data,boolean quick,TransferState transfer,CallbackInfo ci){
    if(!Host.bypass&&Host.trusted(addr.getHost())){ci.cancel();Host.join(parent,addr.getHost(),data);}
  }
}
