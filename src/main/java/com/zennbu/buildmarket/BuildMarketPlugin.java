package com.zennbu.buildmarket;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.GZIPInputStream;

public final class BuildMarketPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private Economy economy;
    private YamlConfiguration listings, data;
    private File listingsFile, dataFile, schematicDir;
    private final Map<UUID, Selection> selections = new HashMap<>();
    private final Map<UUID, String> pending = new HashMap<>();
    private final Map<UUID, Integer> rotations = new HashMap<>();
    private final Map<UUID, Integer> shopPages = new HashMap<>();
    private final Map<UUID, String> shopCategories = new HashMap<>();
    private final Map<UUID, Location> previewAnchors = new HashMap<>();
    private final Map<UUID, Schematic> previewSchematics = new HashMap<>();
    private final Map<UUID, Double> restartRefunds = new HashMap<>();
    private final String previewTitle = color("&8&lCONFIRM BUILD PLACEMENT");
    private NamespacedKey wandKey, listingKey, actionKey;

    @Override public void onEnable() {
        saveDefaultConfig();
        wandKey=new NamespacedKey(this,"selection_wand");
        listingKey=new NamespacedKey(this,"listing");
        actionKey=new NamespacedKey(this,"action");
        schematicDir=new File(getDataFolder(),"schematics");
        if(!schematicDir.exists()) schematicDir.mkdirs();
        listingsFile=new File(getDataFolder(),"buildings.yml");
        if(!listingsFile.exists()) saveResource("buildings.yml",false);
        dataFile=new File(getDataFolder(),"data.yml");
        if(!dataFile.exists()) try { dataFile.createNewFile(); } catch(IOException e){getLogger().severe(e.getMessage());}
        reloadFiles(); loadRestartRefunds(); hookEconomy();
        Objects.requireNonNull(getCommand("buildmarket")).setExecutor(this);
        Objects.requireNonNull(getCommand("buildmarket")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this,this);
        getLogger().info("BuildMarket enabled. Put .schem/.schematic files in "+schematicDir.getPath());
    }
    private void hookEconomy(){
        if(getServer().getPluginManager().getPlugin("Vault")==null){economy=null;return;}
        RegisteredServiceProvider<Economy> rsp=getServer().getServicesManager().getRegistration(Economy.class);
        economy=rsp==null?null:rsp.getProvider();
    }
    private void reloadFiles(){ reloadConfig(); listings=YamlConfiguration.loadConfiguration(listingsFile); data=YamlConfiguration.loadConfiguration(dataFile); }
    private void loadRestartRefunds(){
        restartRefunds.clear();
        ConfigurationSection section=data.getConfigurationSection("restart-refunds");
        if(section!=null)for(String key:section.getKeys(false)){
            try{UUID uuid=UUID.fromString(key);double amount=section.getDouble(key,-1);if(Double.isFinite(amount)&&amount>=0)restartRefunds.put(uuid,amount);}
            catch(IllegalArgumentException ignored){}
        }
    }
    private void saveRestartRefund(UUID uuid,double amount){restartRefunds.put(uuid,amount);data.set("restart-refunds."+uuid,amount);saveData();}
    private void clearRestartRefund(UUID uuid){restartRefunds.remove(uuid);data.set("restart-refunds."+uuid,null);saveData();}
    private void saveData(){try{data.save(dataFile);}catch(IOException ex){getLogger().severe("Could not save data.yml: "+ex.getMessage());}}
    private String msg(String s){return ChatColor.translateAlternateColorCodes('&',getConfig().getString("messages.prefix","&6BuildMarket &8» &r")+s);}
    private String color(String s){return ChatColor.translateAlternateColorCodes('&',s);}
    private ItemStack item(Material m,String name,List<String> lore){
        ItemStack it=new ItemStack(m); ItemMeta meta=it.getItemMeta(); meta.setDisplayName(color(name));
        if(lore!=null)meta.setLore(lore.stream().map(this::color).toList()); it.setItemMeta(meta); return it;
    }
    private Set<String> ids(){
        ConfigurationSection sec=listings.getConfigurationSection("buildings");
        return sec==null?Set.of():sec.getKeys(false);
    }
    private boolean validListing(String id){
        String file=listings.getString("buildings."+id+".file","");
        File f=new File(schematicDir,file);
        try{return f.getCanonicalPath().startsWith(schematicDir.getCanonicalPath()+File.separator)&&f.isFile()
                &&(file.toLowerCase(Locale.ROOT).endsWith(".schem")||file.toLowerCase(Locale.ROOT).endsWith(".schematic"))
                &&listings.getBoolean("buildings."+id+".enabled",true)&&Double.isFinite(listings.getDouble("buildings."+id+".price",-1))&&listings.getDouble("buildings."+id+".price",-1)>=0;}
        catch(IOException e){return false;}
    }
    private void openShop(Player p,int page){
        int safePage=Math.max(0,page); shopPages.put(p.getUniqueId(),safePage);
        Inventory inv=Bukkit.createInventory(null,54,color("&8&lBUILD &6&lMARKET"));
        List<String> categories=new ArrayList<>(); categories.add("All");
        for(String key:ids()) if(validListing(key)){String cat=listings.getString("buildings."+key+".category","Other");if(!categories.contains(cat))categories.add(cat);}
        String selected=shopCategories.getOrDefault(p.getUniqueId(),"All");
        if(!categories.contains(selected)){selected="All";shopCategories.put(p.getUniqueId(),selected);}
        final String activeCategory=selected;
        inv.setItem(4,item(Material.BOOK,"&6Category: &f"+activeCategory,List.of("&7Click to cycle categories")));
        inv.setItem(45,item(Material.ARROW,"&ePrevious page",List.of()));
        inv.setItem(49,item(Material.BARRIER,"&cClose",List.of()));
        inv.setItem(53,item(Material.ARROW,"&eNext page",List.of()));
        List<String> ids=new ArrayList<>(ids()); ids.removeIf(id->!validListing(id) || (!activeCategory.equals("All") && !listings.getString("buildings."+id+".category","Other").equalsIgnoreCase(activeCategory)));
        int start=safePage*45;
        for(int i=start;i<Math.min(start+45,ids.size());i++){
            String id=ids.get(i), path="buildings."+id;
            Material icon=Material.matchMaterial(listings.getString(path+".icon","BRICKS"));
            if(icon==null)icon=Material.BRICKS;
            inv.setItem(i-start,item(icon,listings.getString(path+".name",id),List.of(
                    "&7"+listings.getString(path+".description",""),
                    "&7Price: &6"+(economy==null?"$"+listings.getDouble(path+".price"):economy.format(listings.getDouble(path+".price"))),
                    "&eClick to purchase")));
            ItemMeta meta=inv.getItem(i-start).getItemMeta(); meta.getPersistentDataContainer().set(listingKey,PersistentDataType.STRING,id); inv.getItem(i-start).setItemMeta(meta);
        }
        p.openInventory(inv);
    }
    private void confirm(Player p,String id){
        if(pending.containsKey(p.getUniqueId())){p.sendMessage(msg("&cYou already have an unplaced purchase. Use /buildmarket cancel first."));return;}
        double price=listings.getDouble("buildings."+id+".price");
        if(economy==null){p.sendMessage(msg("&cVault economy is unavailable."));return;}
        if(!validListing(id)){p.sendMessage(msg("&cThis schematic is missing or disabled."));return;}
        if(!economy.has(p,price)){p.sendMessage(msg("&cYou don't have enough money."));return;}
        if(!economy.withdrawPlayer(p,price).transactionSuccess()){p.sendMessage(msg("&cPayment failed."));return;}
        pending.put(p.getUniqueId(),id);
        rotations.put(p.getUniqueId(),0);
        clearRestartRefund(p.getUniqueId());
        Material wandType=Material.matchMaterial(getConfig().getString("settings.selection-wand","BLAZE_ROD"));
        if(wandType==null||!wandType.isItem())wandType=Material.BLAZE_ROD;
        ItemStack wand=item(wandType,"&6BuildMarket Selection Wand",List.of("&7Right-click a block to place.","&7Sneak + right-click: rotate 90°","&7Current rotation: 0°","&7Purchase: &f"+id,"&eUse /buildmarket cancel to cancel"));
        ItemMeta meta=wand.getItemMeta(); meta.getPersistentDataContainer().set(wandKey,PersistentDataType.BYTE,(byte)1); wand.setItemMeta(meta);
        HashMap<Integer,ItemStack> leftovers=p.getInventory().addItem(wand);
        if(!leftovers.isEmpty()){economy.depositPlayer(p,price);pending.remove(p.getUniqueId());p.sendMessage(msg("&cInventory full. Payment refunded."));return;}
        saveRestartRefund(p.getUniqueId(),price);
        p.sendMessage(msg("&aPurchase successful! Selection wand delivered. Right-click your desired placement anchor."));
        p.closeInventory();
    }
    private void openPreview(Player p, Schematic schematic, Location anchor, int rotation) {
        UUID uuid=p.getUniqueId();
        previewAnchors.put(uuid,anchor.clone());
        previewSchematics.put(uuid,schematic);
        int width=(rotation%2==0?schematic.w:schematic.l), length=(rotation%2==0?schematic.l:schematic.w);
        Inventory inv=Bukkit.createInventory(null,27,previewTitle);
        String placementError=placementError(schematic,anchor,rotation);
        inv.setItem(11,actionItem(placementError==null?Material.LIME_CONCRETE:Material.GRAY_CONCRETE,
                placementError==null?"&aConfirm placement":"&cPlacement unavailable", "confirm",
                List.of("&7Size: &f"+width+" x "+schematic.h+" x "+length,
                        "&7Rotation: &f"+(rotation*90)+" degrees",
                        placementError==null?"&eClick to place and consume purchase":"&c"+placementError)));
        inv.setItem(13,item(Material.MAP,"&6Placement preview",List.of(
                "&7Anchor: &f"+anchor.getBlockX()+", "+anchor.getBlockY()+", "+anchor.getBlockZ(),
                "&7World: &f"+anchor.getWorld().getName(),
                "&7Outline particles mark the footprint.")));
        inv.setItem(15,actionItem(Material.RED_CONCRETE,"&cCancel purchase","cancel",
                List.of("&7Cancel and refund your payment.")));
        p.openInventory(inv);
        drawPreview(p,schematic,anchor,rotation);
    }
    private ItemStack actionItem(Material material,String name,String action,List<String> lore){
        ItemStack it=item(material,name,lore);ItemMeta meta=it.getItemMeta();
        meta.getPersistentDataContainer().set(actionKey,PersistentDataType.STRING,action);it.setItemMeta(meta);return it;
    }
    private void drawPreview(Player p,Schematic schematic,Location anchor,int rotation){
        int width=(rotation%2==0?schematic.w:schematic.l), length=(rotation%2==0?schematic.l:schematic.w);
        int step=Math.max(1,Math.max(width,length)/60);
        for(int x=0;x<=width;x+=step)for(int z:new int[]{0,length}){
            p.spawnParticle(Particle.END_ROD,anchor.clone().add(x,0,z),1,0,0,0,0);
            p.spawnParticle(Particle.END_ROD,anchor.clone().add(x,schematic.h,z),1,0,0,0,0);
        }
        for(int z=0;z<=length;z+=step)for(int x:new int[]{0,width}){
            p.spawnParticle(Particle.END_ROD,anchor.clone().add(x,0,z),1,0,0,0,0);
            p.spawnParticle(Particle.END_ROD,anchor.clone().add(x,schematic.h,z),1,0,0,0,0);
        }
    }
    private String placementError(Schematic s,Location anchor,int rotation){
        if(!pWorldAllowed(anchor.getWorld()))return "This world is not allowed.";
        long count=(long)s.w*s.h*s.l;
        if(count>getConfig().getInt("settings.max-schematic-blocks",100000))return "Schematic exceeds the configured size limit.";
        int normalized=Math.floorMod(rotation,4);
        for(int y=0;y<s.h;y++)for(int z=0;z<s.l;z++)for(int x=0;x<s.w;x++){
            Material mat=s.blocks[(y*s.l+z)*s.w+x];if(mat==null||mat.isAir())continue;
            int rx,rz;
            if(normalized==1){rx=s.l-1-z;rz=x;}
            else if(normalized==2){rx=s.w-1-x;rz=s.l-1-z;}
            else if(normalized==3){rx=z;rz=s.w-1-x;}
            else{rx=x;rz=z;}
            Location at=anchor.clone().add(rx,y,rz);
            if(at.getY()<at.getWorld().getMinHeight()||at.getY()>=at.getWorld().getMaxHeight())return "Building exceeds world height.";
            if(!at.getWorld().getWorldBorder().isInside(at))return "Building exceeds world border.";
            if(getConfig().getBoolean("settings.prevent-overlap",true)&&!at.getBlock().isEmpty())return "Building overlaps existing blocks.";
        }
        return null;
    }
    private boolean pWorldAllowed(World world){
        List<String> disabled=getConfig().getStringList("settings.disabled-worlds");
        if(disabled.stream().anyMatch(name->name.equalsIgnoreCase(world.getName())))return false;
        List<String> allowed=getConfig().getStringList("settings.allowed-worlds");
        return allowed.isEmpty()||allowed.stream().anyMatch(name->name.equalsIgnoreCase(world.getName()));
    }
    private void placePending(Player p){
        UUID uuid=p.getUniqueId();String id=pending.get(uuid);
        Schematic schematic=previewSchematics.get(uuid);Location anchor=previewAnchors.get(uuid);
        if(id==null||schematic==null||anchor==null){p.sendMessage(msg("&cPlacement preview expired. Please select a location again."));return;}
        try{
            String error=placementError(schematic,anchor,rotations.getOrDefault(uuid,0));
            if(error!=null){p.sendMessage(msg("&c"+error));openPreview(p,schematic,anchor,rotations.getOrDefault(uuid,0));return;}
            paste(p,schematic,anchor,rotations.getOrDefault(uuid,0));
            pending.remove(uuid);rotations.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);clearRestartRefund(uuid);
            p.closeInventory();p.sendMessage(msg("&aBuilding placed! Purchase consumed."));
        }catch(Exception ex){
            var refund=economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));
            pending.remove(uuid);rotations.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);
            if(refund.transactionSuccess())clearRestartRefund(uuid);
            p.closeInventory();p.sendMessage(msg(refund.transactionSuccess()?"&cPlacement failed; payment refunded.":"&cPlacement failed; refund is saved for your next join."));
            getLogger().warning("Paste failed: "+ex.getMessage());
        }
    }
    private void removePaidWands(Player p){
        for(int slot=0;slot<p.getInventory().getSize();slot++){
            ItemStack stack=p.getInventory().getItem(slot);
            if(stack==null||!stack.hasItemMeta())continue;
            Byte kind=stack.getItemMeta().getPersistentDataContainer().get(wandKey,PersistentDataType.BYTE);
            if(kind!=null&&kind==1)p.getInventory().setItem(slot,null);
        }
    }
    private void cancel(Player p){
        String id=pending.remove(p.getUniqueId());
        if(id!=null){
            double amount=listings.getDouble("buildings."+id+".price");
            if(economy!=null&&economy.depositPlayer(p,amount).transactionSuccess()){
                clearRestartRefund(p.getUniqueId());p.sendMessage(msg("&ePurchase cancelled; payment refunded."));
            }else p.sendMessage(msg("&cRefund is pending. It will be retried when your economy provider is available."));
        }
        rotations.remove(p.getUniqueId()); selections.remove(p.getUniqueId());removePaidWands(p);
        previewAnchors.remove(p.getUniqueId());previewSchematics.remove(p.getUniqueId());
    }
    @Override public void onDisable(){
        for(Map.Entry<UUID,String> entry:pending.entrySet()){
            double amount=listings.getDouble("buildings."+entry.getValue()+".price",-1);
            if(Double.isFinite(amount)&&amount>=0)saveRestartRefund(entry.getKey(),amount);
        }
    }
    @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
        if(a.length==0){if(!(s instanceof Player p)){s.sendMessage("Players only.");return true;} if(!p.hasPermission("buildmarket.use")){p.sendMessage(msg("&cNo permission."));return true;}openShop(p,0);return true;}
        if(a[0].equalsIgnoreCase("reload")&&s.hasPermission("buildmarket.admin")){reloadFiles();hookEconomy();s.sendMessage(msg("&aReloaded."));return true;}
        if(a[0].equalsIgnoreCase("wand")&&s instanceof Player p&&p.hasPermission("buildmarket.admin")){giveAdminWand(p);return true;}
        if(a[0].equalsIgnoreCase("cancel")&&s instanceof Player p){cancel(p);p.sendMessage(msg("&eCancelled."));return true;}
        if(a[0].equalsIgnoreCase("preview")&&s instanceof Player p){
            UUID uuid=p.getUniqueId();Schematic schematic=previewSchematics.get(uuid);Location anchor=previewAnchors.get(uuid);
            if(schematic==null||anchor==null){p.sendMessage(msg("&cNo saved placement preview. Right-click a placement block with your paid wand first."));return true;}
            openPreview(p,schematic,anchor,rotations.getOrDefault(uuid,0));return true;
        }
        if(a[0].equalsIgnoreCase("status")&&s.hasPermission("buildmarket.admin")){s.sendMessage(msg("&7Listings: &f"+ids().size()+" &7| Vault: "+(economy==null?"&cUnavailable":"&aConnected")));return true;}
        s.sendMessage(msg("&e/buildmarket [reload|wand|cancel|status]"));return true;
    }
    private void giveAdminWand(Player p){
        ItemStack wand=item(Material.BLAZE_ROD,"&6BuildMarket Admin Selection Wand",List.of("&7Left-click: first corner","&7Right-click: second corner"));
        ItemMeta m=wand.getItemMeta();m.getPersistentDataContainer().set(wandKey,PersistentDataType.BYTE,(byte)2);wand.setItemMeta(m);p.getInventory().addItem(wand);
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){return args.length==1?List.of("reload","wand","cancel","status","preview").stream().filter(x->x.startsWith(args[0].toLowerCase())).toList():List.of();}
    @EventHandler public void onClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;
        if(e.getView().getTitle().equals(previewTitle)){
            e.setCancelled(true);if(e.getCurrentItem()==null)return;
            ItemMeta previewMeta=e.getCurrentItem().getItemMeta();if(previewMeta==null)return;
            String action=previewMeta.getPersistentDataContainer().get(actionKey,PersistentDataType.STRING);
            if("confirm".equals(action)){placePending(p);return;}
            if("cancel".equals(action)){cancel(p);p.closeInventory();p.sendMessage(msg("&ePurchase cancelled; payment refunded."));}
            return;
        }
        if(!e.getView().getTitle().equals(color("&8&lBUILD &6&lMARKET")))return;
        e.setCancelled(true); if(e.getCurrentItem()==null)return;
        ItemMeta meta=e.getCurrentItem().getItemMeta();if(meta==null)return;
        String id=meta.getPersistentDataContainer().get(listingKey,PersistentDataType.STRING);
        if(id!=null){confirm(p,id);return;}
        if(e.getRawSlot()==49)p.closeInventory();
        if(e.getRawSlot()==4){
            List<String> cats=new ArrayList<>();cats.add("All");
            for(String key:ids())if(validListing(key)){String cat=listings.getString("buildings."+key+".category","Other");if(!cats.contains(cat))cats.add(cat);}
            int idx=cats.indexOf(shopCategories.getOrDefault(p.getUniqueId(),"All"));
            shopCategories.put(p.getUniqueId(),cats.get((idx+1)%cats.size()));openShop(p,0);
        }
        if(e.getRawSlot()==45)openShop(p,Math.max(0,shopPages.getOrDefault(p.getUniqueId(),0)-1));
        if(e.getRawSlot()==53)openShop(p,shopPages.getOrDefault(p.getUniqueId(),0)+1);
    }
    @EventHandler public void onInteract(PlayerInteractEvent e){
        if(e.getItem()==null||!e.getItem().hasItemMeta())return;
        Byte kind=e.getItem().getItemMeta().getPersistentDataContainer().get(wandKey,PersistentDataType.BYTE);
        if(kind==null)return;
        e.setCancelled(true);Player p=e.getPlayer();Block b=e.getClickedBlock();if(b==null)return;
        if(kind==2){
            Selection sel=selections.computeIfAbsent(p.getUniqueId(),k->new Selection());
            if(e.getAction()==Action.LEFT_CLICK_BLOCK){sel.a=b.getLocation();p.sendMessage(msg("&aFirst corner set."));}
            else if(e.getAction()==Action.RIGHT_CLICK_BLOCK){sel.b=b.getLocation();p.sendMessage(msg("&aSecond corner set."));}
            return;
        }
        if(kind==1&&e.getAction()==Action.RIGHT_CLICK_BLOCK){
            if(p.isSneaking()){
                int next=(rotations.getOrDefault(p.getUniqueId(),0)+1)%4;rotations.put(p.getUniqueId(),next);
                p.sendMessage(msg("&eRotation set to &6"+(next*90)+"&e degrees."));return;
            }
            String id=pending.get(p.getUniqueId());if(id==null){p.sendMessage(msg("&cNo active purchase."));return;}
            Location anchor=b.getLocation().add(0,1,0);
            p.getInventory().removeItem(e.getItem());
            int selectedRotation=rotations.getOrDefault(p.getUniqueId(),0);
            getServer().getScheduler().runTaskAsynchronously(this,()->{
                try{
                    File schematicFile=new File(schematicDir,listings.getString("buildings."+id+".file"));
                    Schematic sch=Schematic.load(schematicFile);
                    getServer().getScheduler().runTask(this,()->{
                        if(!p.isOnline()||!id.equals(pending.get(p.getUniqueId())))return;
                        try{openPreview(p,sch,anchor,selectedRotation);}
                        catch(Exception ex){economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));pending.remove(p.getUniqueId());rotations.remove(p.getUniqueId());clearRestartRefund(p.getUniqueId());p.sendMessage(msg("&cPreview failed; payment refunded."));}
                    });
                }catch(Exception ex){getServer().getScheduler().runTask(this,()->{
                        if(!p.isOnline()||!id.equals(pending.get(p.getUniqueId())))return;
                        economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));pending.remove(p.getUniqueId());rotations.remove(p.getUniqueId());clearRestartRefund(p.getUniqueId());p.sendMessage(msg("&cCould not read schematic; payment refunded."));getLogger().warning("Schematic read failed: "+ex.getMessage());});}
            });
        }
    }
    private void paste(Player p,Schematic s,Location anchor,int rotation){
        String error=placementError(s,anchor,rotation);
        if(error!=null)throw new IllegalStateException(error);
        int normalized=Math.floorMod(rotation,4);
        for(int y=0;y<s.h;y++)for(int z=0;z<s.l;z++)for(int x=0;x<s.w;x++){
            Material mat=s.blocks[(y*s.l+z)*s.w+x];if(mat==null||mat.isAir())continue;
            int rx,rz;
            if(normalized==1){rx=s.l-1-z;rz=x;}
            else if(normalized==2){rx=s.w-1-x;rz=s.l-1-z;}
            else if(normalized==3){rx=z;rz=s.w-1-x;}
            else{rx=x;rz=z;}
            Location at=anchor.clone().add(rx,y,rz);
            if(at.getY()<at.getWorld().getMinHeight()||at.getY()>=at.getWorld().getMaxHeight())throw new IllegalStateException("Building exceeds world height");
            if(!at.getWorld().getWorldBorder().isInside(at))throw new IllegalStateException("Building exceeds world border");
            Block target=at.getBlock();
            if(getConfig().getBoolean("settings.prevent-overlap",true)&&!target.isEmpty())throw new IllegalStateException("Placement overlaps existing blocks");
        }
        for(int y=0;y<s.h;y++)for(int z=0;z<s.l;z++)for(int x=0;x<s.w;x++){
            Material mat=s.blocks[(y*s.l+z)*s.w+x];if(mat==null)continue;
            int rx,rz;
            if(normalized==1){rx=s.l-1-z;rz=x;}
            else if(normalized==2){rx=s.w-1-x;rz=s.l-1-z;}
            else if(normalized==3){rx=z;rz=s.w-1-x;}
            else{rx=x;rz=z;}
            Block target=anchor.clone().add(rx,y,rz).getBlock();
            int sourceIndex=(y*s.l+z)*s.w+x;
            target.setType(mat,false);
            String state=s.blockStates==null?null:s.blockStates[sourceIndex];
            if(state!=null&&!state.isBlank()){
                try{
                    BlockData blockData=Bukkit.createBlockData(state);
                    StructureRotation turn=switch(normalized){
                        case 1->StructureRotation.CLOCKWISE_90;
                        case 2->StructureRotation.CLOCKWISE_180;
                        case 3->StructureRotation.COUNTERCLOCKWISE_90;
                        default->StructureRotation.NONE;
                    };
                    if(normalized!=0)blockData.rotate(turn);
                    target.setBlockData(blockData,false);
                }catch(RuntimeException ignored){target.setType(mat,false);}
            }
        }
        restoreContainerData(s,anchor,normalized);
    }
    // Restores basic vanilla container slots; custom item components are intentionally not fabricated.
    private void restoreContainerData(Schematic schematic,Location anchor,int rotation){
        for(BlockEntityData entity:schematic.blockEntities){
            int rx,rz;
            if(rotation==1){rx=schematic.l-1-entity.z;rz=entity.x;}
            else if(rotation==2){rx=schematic.w-1-entity.x;rz=schematic.l-1-entity.z;}
            else if(rotation==3){rx=entity.z;rz=schematic.w-1-entity.x;}
            else{rx=entity.x;rz=entity.z;}
            org.bukkit.block.BlockState state=anchor.clone().add(rx,entity.y,rz).getBlock().getState();
            if(!(state instanceof InventoryHolder holder))continue;
            Inventory inventory=holder.getInventory();
            for(ContainerItem item:entity.items){
                if(item.slot<0||item.slot>=inventory.getSize()||item.material==null||item.material.isAir()||item.amount<1)continue;
                inventory.setItem(item.slot,new ItemStack(item.material,Math.min(item.amount,item.material.getMaxStackSize())));
            }
            state.update(true,false);
        }
    }
    @EventHandler public void onJoin(PlayerJoinEvent e){
        Player p=e.getPlayer();UUID uuid=p.getUniqueId();Double amount=restartRefunds.get(uuid);
        if(amount!=null){
            if(economy==null){getLogger().warning("Cannot refund "+p.getName()+" yet: Vault economy unavailable.");return;}
            economy.depositPlayer(p,amount);clearRestartRefund(uuid);
            p.sendMessage(msg("&eYour unfinished purchase from the previous server session was refunded."));
        }
    }
    @EventHandler public void onPaidWandDrop(PlayerDropItemEvent e){
        ItemStack item=e.getItemDrop().getItemStack();
        if(item.hasItemMeta()&&item.getItemMeta().getPersistentDataContainer().has(wandKey,PersistentDataType.BYTE)){
            e.setCancelled(true);e.getPlayer().sendMessage(msg("&cBuildMarket selection wands cannot be dropped."));
        }
    }
    @EventHandler public void onQuit(PlayerQuitEvent e){
        Player p=e.getPlayer();UUID uuid=p.getUniqueId();String id=pending.remove(uuid);removePaidWands(p);
        if(id!=null){
            double amount=listings.getDouble("buildings."+id+".price");
            if(economy!=null&&economy.depositPlayer(p,amount).transactionSuccess()){
                clearRestartRefund(uuid);getLogger().info("Refunded pending BuildMarket purchase for "+p.getName()+" after disconnect.");
            }else saveRestartRefund(uuid,amount);
        }
        rotations.remove(uuid);selections.remove(uuid);shopPages.remove(uuid);shopCategories.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);
    }
    private record ContainerItem(int slot,int amount,Material material){}
    private record BlockEntityData(int x,int y,int z,List<ContainerItem> items){}
    private static final class Selection{Location a,b;}
    private static final class Schematic{
        int w,h,l;Material[] blocks;String[] blockStates;
        List<BlockEntityData> blockEntities=new ArrayList<>();
        static Schematic load(File f)throws Exception{
            if(!f.isFile())throw new FileNotFoundException(f.getName());
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(f.toPath()))))){
                Nbt n=new Nbt(in);Map<String,Object> root=n.readRoot();Schematic s=new Schematic();
                s.w=num(root.get("Width"));s.h=num(root.get("Height"));s.l=num(root.get("Length"));
                if(s.w<1||s.h<1||s.l<1||((long)s.w*s.h*s.l)>500000)throw new IOException("Invalid dimensions");
                s.blocks=new Material[s.w*s.h*s.l];s.blockStates=new String[s.blocks.length];
                Map<?,?> spongeBlocks=root.get("Blocks") instanceof Map<?,?> nested?nested:null;
                Object pal=root.get("Palette");
                Object raw=root.get("BlockData");
                if(spongeBlocks!=null){
                    if(pal==null)pal=spongeBlocks.get("Palette");
                    if(raw==null)raw=spongeBlocks.get("Data");
                }
                if(pal instanceof Map<?,?> palette&&raw instanceof byte[] bytes){
                    Map<Integer,Material> byId=new HashMap<>();
                    Map<Integer,String> stateById=new HashMap<>();
                    for(Map.Entry<?,?> entry:palette.entrySet()){
                        if(entry.getValue() instanceof Number number){
                            String state=String.valueOf(entry.getKey());
                            String materialName=state.contains("[")?state.substring(0,state.indexOf('[')):state;
                            Material material=Material.matchMaterial(materialName);
                            if(material!=null){byId.put(number.intValue(),material);stateById.put(number.intValue(),state);}
                        }
                    }
                    int[] values=varints(bytes,s.blocks.length);
                    for(int i=0;i<values.length;i++){
                        s.blocks[i]=byId.getOrDefault(values[i],Material.AIR);
                        s.blockStates[i]=stateById.get(values[i]);
                    }
                }else if(root.get("Blocks") instanceof byte[] legacy){
                    byte[] blockData=root.get("Data") instanceof byte[] d?d:new byte[legacy.length];
                    byte[] add=root.get("AddBlocks") instanceof byte[] a?a:null;
                    for(int i=0;i<Math.min(legacy.length,s.blocks.length);i++){
                        int id=legacy[i]&255;
                        if(add!=null&&i/2<add.length){int packed=add[i/2]&255;id|=((i&1)==0?(packed&15):((packed>>4)&15))<<8;}
                        s.blocks[i]=legacyMaterial(id,blockData[i]&15);
                    }
                }else throw new IOException("Unsupported schematic NBT format");
                Object rawEntities=root.get("BlockEntities");
                if(!(rawEntities instanceof List<?>))rawEntities=root.get("TileEntities");
                if(rawEntities instanceof List<?> entities){
                    for(Object rawEntity:entities){
                        if(!(rawEntity instanceof Map<?,?> entity))continue;
                        int ex=num(entity.get("x")),ey=num(entity.get("y")),ez=num(entity.get("z"));
                        if(ex<0||ex>=s.w||ey<0||ey>=s.h||ez<0||ez>=s.l)continue;
                        List<ContainerItem> contents=new ArrayList<>();
                        Object rawItems=entity.get("Items");
                        if(rawItems instanceof List<?> items)for(Object rawItem:items){
                            if(!(rawItem instanceof Map<?,?> stack))continue;
                            int slot=num(stack.get("Slot"));
                            int amount=num(stack.containsKey("Count")?stack.get("Count"):stack.get("count"));
                            Object rawId=stack.get("id");
                            if(!(rawId instanceof String itemId))continue;
                            String materialName=itemId.startsWith("minecraft:")?itemId.substring(10):itemId;
                            Material material=Material.matchMaterial(materialName);
                            contents.add(new ContainerItem(slot,amount,material));
                        }
                        s.blockEntities.add(new BlockEntityData(ex,ey,ez,contents));
                    }
                }
                return s;
            }
        }
        static int num(Object o){return o instanceof Number n?n.intValue():0;}
        static int[] varints(byte[] b,int expected)throws IOException{int[] out=new int[expected];int p=0;for(int i=0;i<expected;i++){int v=0,shift=0;while(true){if(p>=b.length||shift>28)throw new IOException("Invalid BlockData");int x=b[p++]&255;v|=(x&127)<<shift;if((x&128)==0)break;shift+=7;}out[i]=v;}return out;}
        static Material legacyMaterial(int id,int data){
            String[] colors={"WHITE","ORANGE","MAGENTA","LIGHT_BLUE","YELLOW","LIME","PINK","GRAY","LIGHT_GRAY","CYAN","PURPLE","BLUE","BROWN","GREEN","RED","BLACK"};
            String name=switch(id){
                case 0->"AIR";case 1->switch(data){case 1->"GRANITE";case 2->"POLISHED_GRANITE";case 3->"DIORITE";case 4->"POLISHED_DIORITE";case 5->"ANDESITE";case 6->"POLISHED_ANDESITE";default->"STONE";};
                case 2->"GRASS_BLOCK";case 3->switch(data){case 1->"COARSE_DIRT";case 2->"PODZOL";default->"DIRT";};
                case 4->"COBBLESTONE";case 5->new String[]{"OAK_PLANKS","SPRUCE_PLANKS","BIRCH_PLANKS","JUNGLE_PLANKS","ACACIA_PLANKS","DARK_OAK_PLANKS"}[Math.min(data,5)];
                case 6->new String[]{"OAK_SAPLING","SPRUCE_SAPLING","BIRCH_SAPLING","JUNGLE_SAPLING","ACACIA_SAPLING","DARK_OAK_SAPLING"}[Math.min(data,5)];
                case 7->"BEDROCK";case 8,9->"WATER";case 10,11->"LAVA";case 12->"SAND";case 13->"GRAVEL";case 14->"GOLD_ORE";case 15->"IRON_ORE";case 16->"COAL_ORE";
                case 17->new String[]{"OAK_LOG","SPRUCE_LOG","BIRCH_LOG","JUNGLE_LOG"}[Math.min(data&3,3)];
                case 18->new String[]{"OAK_LEAVES","SPRUCE_LEAVES","BIRCH_LEAVES","JUNGLE_LEAVES"}[Math.min(data&3,3)];
                case 19->"SPONGE";case 20->"GLASS";case 21->"LAPIS_ORE";case 22->"LAPIS_BLOCK";case 23->"DISPENSER";case 24->"SANDSTONE";case 25->"NOTE_BLOCK";
                case 26->"RED_BED";case 27->"POWERED_RAIL";case 28->"DETECTOR_RAIL";case 29->"STICKY_PISTON";case 30->"COBWEB";case 31->"SHORT_GRASS";case 32->"DEAD_BUSH";case 33->"PISTON";case 34->"PISTON_HEAD";case 35->colors[Math.min(data&15,15)]+"_WOOL";
                case 37->"DANDELION";case 38->"POPPY";case 39->"BROWN_MUSHROOM";case 40->"RED_MUSHROOM";case 41->"GOLD_BLOCK";case 42->"IRON_BLOCK";case 43,44->"STONE_SLAB";case 45->"BRICKS";case 46->"TNT";case 47->"BOOKSHELF";case 48->"MOSSY_COBBLESTONE";case 49->"OBSIDIAN";case 50->"TORCH";case 51->"FIRE";case 52->"SPAWNER";case 53->"OAK_STAIRS";case 54->"CHEST";case 56->"DIAMOND_ORE";case 57->"DIAMOND_BLOCK";case 58->"CRAFTING_TABLE";case 60->"FARMLAND";case 61,62->"FURNACE";case 63->"OAK_SIGN";case 64->"OAK_DOOR";case 65->"LADDER";case 66->"RAIL";case 67->"COBBLESTONE_STAIRS";case 68->"OAK_WALL_SIGN";case 69->"LEVER";case 70->"STONE_PRESSURE_PLATE";case 71->"IRON_DOOR";case 72->"OAK_PRESSURE_PLATE";case 73,74->"REDSTONE_ORE";case 75,76->"REDSTONE_TORCH";case 77->"STONE_BUTTON";case 78->"SNOW";case 79->"ICE";case 80->"SNOW_BLOCK";case 81->"CACTUS";case 82->"CLAY";case 83->"SUGAR_CANE";case 84->"JUKEBOX";case 85->"OAK_FENCE";case 86->"CARVED_PUMPKIN";case 87->"NETHERRACK";case 88->"SOUL_SAND";case 89->"GLOWSTONE";case 90->"NETHER_PORTAL";case 91->"JACK_O_LANTERN";case 92->"CAKE";case 93,94->"REPEATER";case 95->colors[Math.min(data&15,15)]+"_STAINED_GLASS";case 96->"OAK_TRAPDOOR";case 97->"INFESTED_STONE";case 98->switch(data){case 1->"MOSSY_STONE_BRICKS";case 2->"CRACKED_STONE_BRICKS";case 3->"CHISELED_STONE_BRICKS";default->"STONE_BRICKS";};case 99->"BROWN_MUSHROOM_BLOCK";case 100->"RED_MUSHROOM_BLOCK";case 101->"IRON_BARS";case 102->"GLASS_PANE";case 103->"MELON";case 106->"VINE";case 107->"OAK_FENCE_GATE";case 108->"BRICK_STAIRS";case 109->"STONE_BRICK_STAIRS";case 110->"MYCELIUM";case 111->"LILY_PAD";case 112->"NETHER_BRICKS";case 113->"NETHER_BRICK_FENCE";case 114->"NETHER_BRICK_STAIRS";case 116->"ENCHANTING_TABLE";case 117->"BREWING_STAND";case 118->"CAULDRON";case 119->"END_PORTAL";case 120->"END_PORTAL_FRAME";case 121->"END_STONE";case 122->"DRAGON_EGG";case 123,124->"REDSTONE_LAMP";case 125,126->"OAK_SLAB";case 127->"COCOA";case 128->"SANDSTONE_STAIRS";case 129->"EMERALD_ORE";case 130->"ENDER_CHEST";case 131->"TRIPWIRE_HOOK";case 132->"TRIPWIRE";case 133->"EMERALD_BLOCK";case 134->"SPRUCE_STAIRS";case 135->"BIRCH_STAIRS";case 136->"JUNGLE_STAIRS";case 137->"COMMAND_BLOCK";case 138->"BEACON";case 139->"COBBLESTONE_WALL";case 140->"FLOWER_POT";case 141->"CARROTS";case 142->"POTATOES";case 143->"OAK_BUTTON";case 145->"ANVIL";case 146->"TRAPPED_CHEST";case 147->"LIGHT_WEIGHTED_PRESSURE_PLATE";case 148->"HEAVY_WEIGHTED_PRESSURE_PLATE";case 149,150->"COMPARATOR";case 151->"DAYLIGHT_DETECTOR";case 152->"REDSTONE_BLOCK";case 153->"NETHER_QUARTZ_ORE";case 154->"HOPPER";case 155->"QUARTZ_BLOCK";case 156->"QUARTZ_STAIRS";case 157->"ACTIVATOR_RAIL";case 158->"DROPPER";case 159->colors[Math.min(data&15,15)]+"_TERRACOTTA";case 160->"WHITE_STAINED_GLASS_PANE";case 161->"ACACIA_LEAVES";case 162->"ACACIA_LOG";case 163->"ACACIA_STAIRS";case 164->"DARK_OAK_STAIRS";case 165->"SLIME_BLOCK";case 166->"BARRIER";case 167->"IRON_TRAPDOOR";case 168->"PRISMARINE";case 169->"SEA_LANTERN";case 170->"HAY_BLOCK";case 171->colors[Math.min(data&15,15)]+"_CARPET";case 172->"TERRACOTTA";case 173->"COAL_BLOCK";case 174->"PACKED_ICE";case 175->"SUNFLOWER";case 179->"RED_SANDSTONE";case 180->"RED_SANDSTONE_STAIRS";case 181,182->"RED_SANDSTONE_SLAB";case 183->"SPRUCE_FENCE_GATE";case 184->"BIRCH_FENCE_GATE";case 185->"JUNGLE_FENCE_GATE";case 186->"DARK_OAK_FENCE_GATE";case 187->"ACACIA_FENCE_GATE";case 188->"SPRUCE_FENCE";case 189->"BIRCH_FENCE";case 190->"JUNGLE_FENCE";case 191->"DARK_OAK_FENCE";case 192->"ACACIA_FENCE";case 198->"END_ROD";case 199->"CHORUS_PLANT";case 200->"CHORUS_FLOWER";case 201->"PURPUR_BLOCK";case 202->"PURPUR_PILLAR";case 203->"PURPUR_STAIRS";case 204,205->"PURPUR_SLAB";case 206->"END_STONE_BRICKS";case 207->"BEETROOTS";case 208->"GRASS_PATH";case 209->"END_GATEWAY";case 210->"REPEATING_COMMAND_BLOCK";case 211->"CHAIN_COMMAND_BLOCK";case 212->"FROSTED_ICE";case 213->"MAGMA_BLOCK";case 214->"NETHER_WART_BLOCK";case 215->"RED_NETHER_BRICKS";case 216->"BONE_BLOCK";case 217->"STRUCTURE_VOID";case 218->"OBSERVER";case 219,220,221,222,223,224,225,226,227,228,229,230,231,232,233,234->"SHULKER_BOX";case 235,236,237,238,239,240,241,242,243,244,245,246,247,248,249,250->"WHITE_GLAZED_TERRACOTTA";case 251->colors[Math.min(data&15,15)]+"_CONCRETE";case 252->colors[Math.min(data&15,15)]+"_CONCRETE_POWDER";case 255->"STRUCTURE_BLOCK";default->"AIR";
            };
            Material material=Material.matchMaterial(name);
            return material==null?Material.AIR:material;
        }
    }
    private static final class Nbt{
        final DataInputStream in;Nbt(DataInputStream in){this.in=in;}
        Map<String,Object> readRoot()throws IOException{int type=in.readUnsignedByte();if(type!=10)throw new IOException("NBT root is not compound");in.readUTF();return (Map<String,Object>)payload(10);}
        Object payload(int t)throws IOException{return switch(t){
            case 1->in.readByte();case 2->in.readShort();case 3->in.readInt();case 4->in.readLong();case 5->in.readFloat();case 6->in.readDouble();case 7->{int n=in.readInt();byte[] b=new byte[n];in.readFully(b);yield b;}
            case 8->in.readUTF();case 9->{int child=in.readUnsignedByte(),n=in.readInt();List<Object> a=new ArrayList<>(n);for(int i=0;i<n;i++)a.add(payload(child));yield a;}
            case 10->{Map<String,Object> m=new LinkedHashMap<>();while(true){int child=in.readUnsignedByte();if(child==0)break;String name=in.readUTF();m.put(name,payload(child));}yield m;}
            case 11->{int n=in.readInt();int[] a=new int[n];for(int i=0;i<n;i++)a[i]=in.readInt();yield a;}
            case 12->{int n=in.readInt();long[] a=new long[n];for(int i=0;i<n;i++)a[i]=in.readLong();yield a;}
            default->throw new IOException("Unknown NBT tag "+t);
        };}
    }
}
