package com.codex.blacklight.firearms;
import net.minecraft.world.item.*;
import net.minecraft.network.chat.Component;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.bus.api.IEventBus;

public final class FirearmsRegistry {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("blacklight");
    private static final DeferredRegister<CreativeModeTab> TABS=DeferredRegister.create(Registries.CREATIVE_MODE_TAB,"blacklight");
    private static final Map<String,Supplier<? extends Item>> AMMO=new LinkedHashMap<>();
    private static final Map<String,Supplier<? extends FirearmItem>> WEAPONS=new LinkedHashMap<>();
    static {
        for(var d:WeaponCatalog.ALL){
            if(!AMMO.containsKey(d.ammoId())){String id=d.ammoId();AMMO.put(id,ITEMS.registerItem(id,props->new Item(props){
                @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag){
                    lines.add(Component.translatable("tooltip.blacklight.round_"+id));
                    for(var gun:WeaponCatalog.ALL)if(id.equals(gun.ammoId()))lines.add(Component.translatable("tooltip.blacklight.fits",Component.translatable("item.blacklight."+gun.id())));
                }
            },new Item.Properties()));}
            WEAPONS.put(d.id(),ITEMS.registerItem(d.id(),props->new FirearmItem(props,d),new Item.Properties().stacksTo(1)));
        }
        TABS.register("military_weapons",()->CreativeModeTab.builder().title(Component.translatable("itemGroup.blacklight.military_weapons"))
                .icon(()->weapon(WeaponCatalog.RIFLE.id()).getDefaultInstance())
                .displayItems((parameters,output)->{var seen=new HashSet<String>();for(var gun:WeaponCatalog.ALL){output.accept(weapon(gun.id()));if(seen.add(gun.ammoId()))output.accept(ammo(gun.ammoId()));}output.accept(Items.TNT);}).build());
    }
    public static Item ammo(String id){return AMMO.get(id).get();}
    public static FirearmItem weapon(String id){return WEAPONS.get(id).get();}
    public static void register(IEventBus bus){ITEMS.register(bus);TABS.register(bus);}
    private FirearmsRegistry(){}
}
