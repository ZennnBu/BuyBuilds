package com.zennbu.buildmarket;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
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
        reloadFiles(); hookEconomy();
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
                &&listings.getBoolean("buildings."+id+".enabled",true)&&listings.getDouble("buildings."+id+".price",-1)>=0;}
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
        double price=listings.getDouble("buildings."+id+".price");
        if(economy==null){p.sendMessage(msg("&cVault economy is unavailable."));return;}
        if(!validListing(id)){p.sendMessage(msg("&cThis schematic is missing or disabled."));return;}
        if(!economy.has(p,price)){p.sendMessage(msg("&cYou don't have enough money."));return;}
        if(!economy.withdrawPlayer(p,price).transactionSuccess()){p.sendMessage(msg("&cPayment failed."));return;}
        pending.put(p.getUniqueId(),id);
        rotations.put(p.getUniqueId(),0);
        Material wandType=Material.matchMaterial(getConfig().getString("settings.selection-wand","BLAZE_ROD"));
        if(wandType==null||!wandType.isItem())wandType=Material.BLAZE_ROD;
        ItemStack wand=item(wandType,"&6BuildMarket Selection Wand",List.of("&7Right-click a block to place.","&7Sneak + right-click: rotate 90°","&7Current rotation: 0°","&7Purchase: &f"+id,"&eUse /buildmarket cancel to cancel"));
        ItemMeta meta=wand.getItemMeta(); meta.getPersistentDataContainer().set(wandKey,PersistentDataType.BYTE,(byte)1); wand.setItemMeta(meta);
        HashMap<Integer,ItemStack> leftovers=p.getInventory().addItem(wand);
        if(!leftovers.isEmpty()){economy.depositPlayer(p,price);pending.remove(p.getUniqueId());p.sendMessage(msg("&cInventory full. Payment refunded."));return;}
        p.sendMessage(msg("&aPurchase successful! Selection wand delivered. Right-click your desired placement anchor."));
        p.closeInventory();
    }
    private void openPreview(Player p, Schematic schematic, Location anchor, int rotation) {
        UUID uuid=p.getUniqueId();
        previewAnchors.put(uuid,anchor.clone());
        previewSchematics.put(uuid,schematic);
        int width=(rotation%2==0?schematic.w:schematic.l), length=(rotation%2==0?schematic.l:schematic.w);
        Inventory inv=Bukkit.createInventory(null,27,previewTitle);
        inv.setItem(11,actionItem(Material.LIME_CONCRETE,"&aConfirm placement", "confirm",
                List.of("&7Size: &f"+width+" x "+schematic.h+" x "+length,
                        "&7Rotation: &f"+(rotation*90)+" degrees",
                        "&eClick to place and consume purchase")));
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
    private void placePending(Player p){
        UUID uuid=p.getUniqueId();String id=pending.get(uuid);
        Schematic schematic=previewSchematics.get(uuid);Location anchor=previewAnchors.get(uuid);
        if(id==null||schematic==null||anchor==null){p.sendMessage(msg("&cPlacement preview expired. Please select a location again."));return;}
        try{
            paste(p,schematic,anchor,rotations.getOrDefault(uuid,0));
            pending.remove(uuid);rotations.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);
            p.closeInventory();p.sendMessage(msg("&aBuilding placed! Purchase consumed."));
        }catch(Exception ex){
            economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));
            pending.remove(uuid);rotations.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);
            p.closeInventory();p.sendMessage(msg("&cPlacement failed; payment refunded."));
            getLogger().warning("Paste failed: "+ex.getMessage());
        }
    }
    private void cancel(Player p){
        String id=pending.remove(p.getUniqueId());
        if(id!=null&&economy!=null){economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));p.sendMessage(msg("&ePurchase cancelled; payment refunded."));}
        rotations.remove(p.getUniqueId()); selections.remove(p.getUniqueId());
        previewAnchors.remove(p.getUniqueId());previewSchematics.remove(p.getUniqueId());
    }
    @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
        if(a.length==0){if(!(s instanceof Player p)){s.sendMessage("Players only.");return true;} if(!p.hasPermission("buildmarket.use")){p.sendMessage(msg("&cNo permission."));return true;}openShop(p,0);return true;}
        if(a[0].equalsIgnoreCase("reload")&&s.hasPermission("buildmarket.admin")){reloadFiles();hookEconomy();s.sendMessage(msg("&aReloaded."));return true;}
        if(a[0].equalsIgnoreCase("wand")&&s instanceof Player p&&p.hasPermission("buildmarket.admin")){giveAdminWand(p);return true;}
        if(a[0].equalsIgnoreCase("cancel")&&s instanceof Player p){cancel(p);p.sendMessage(msg("&eCancelled."));return true;}
        if(a[0].equalsIgnoreCase("status")&&s.hasPermission("buildmarket.admin")){s.sendMessage(msg("&7Listings: &f"+ids().size()+" &7| Vault: "+(economy==null?"&cUnavailable":"&aConnected")));return true;}
        s.sendMessage(msg("&e/buildmarket [reload|wand|cancel|status]"));return true;
    }
    private void giveAdminWand(Player p){
        ItemStack wand=item(Material.BLAZE_ROD,"&6BuildMarket Admin Selection Wand",List.of("&7Left-click: first corner","&7Right-click: second corner"));
        ItemMeta m=wand.getItemMeta();m.getPersistentDataContainer().set(wandKey,PersistentDataType.BYTE,(byte)2);wand.setItemMeta(m);p.getInventory().addItem(wand);
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){return args.length==1?List.of("reload","wand","cancel","status").stream().filter(x->x.startsWith(args[0].toLowerCase())).toList():List.of();}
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
                        catch(Exception ex){economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));pending.remove(p.getUniqueId());rotations.remove(p.getUniqueId());p.sendMessage(msg("&cPreview failed; payment refunded."));}
                    });
                }catch(Exception ex){getServer().getScheduler().runTask(this,()->{
                        if(!p.isOnline()||!id.equals(pending.get(p.getUniqueId())))return;
                        economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));pending.remove(p.getUniqueId());rotations.remove(p.getUniqueId());p.sendMessage(msg("&cCould not read schematic; payment refunded."));getLogger().warning("Schematic read failed: "+ex.getMessage());});}
            });
        }
    }
    private void paste(Player p,Schematic s,Location anchor,int rotation){
        if(!p.hasPermission("buildmarket.admin")&&!getConfig().getStringList("settings.allowed-worlds").isEmpty()
                &&!getConfig().getStringList("settings.allowed-worlds").contains(anchor.getWorld().getName()))throw new IllegalStateException("World not allowed");
        long count=(long)s.w*s.h*s.l;if(count>getConfig().getInt("settings.max-schematic-blocks",100000))throw new IllegalStateException("Schematic too large");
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
            anchor.clone().add(rx,y,rz).getBlock().setType(mat,false);
        }
    }
    @EventHandler public void onQuit(PlayerQuitEvent e){
        Player p=e.getPlayer();UUID uuid=p.getUniqueId();String id=pending.remove(uuid);
        if(id!=null&&economy!=null){economy.depositPlayer(p,listings.getDouble("buildings."+id+".price"));getLogger().info("Refunded pending BuildMarket purchase for "+p.getName()+" after disconnect.");}
        rotations.remove(uuid);selections.remove(uuid);shopPages.remove(uuid);shopCategories.remove(uuid);previewAnchors.remove(uuid);previewSchematics.remove(uuid);
    }
    private static final class Selection{Location a,b;}
    private static final class Schematic{
        int w,h,l;Material[] blocks;
        static Schematic load(File f)throws Exception{
            if(!f.isFile())throw new FileNotFoundException(f.getName());
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(f.toPath()))))){
                Nbt n=new Nbt(in);Map<String,Object> root=n.readRoot();Schematic s=new Schematic();
                s.w=num(root.get("Width"));s.h=num(root.get("Height"));s.l=num(root.get("Length"));
                if(s.w<1||s.h<1||s.l<1||((long)s.w*s.h*s.l)>500000)throw new IOException("Invalid dimensions");
                s.blocks=new Material[s.w*s.h*s.l];
                Object pal=root.get("Palette");Object raw=root.get("BlockData");
                if(pal instanceof Map<?,?> palette&&raw instanceof byte[] bytes){
                    Map<Integer,Material> byId=new HashMap<>();palette.forEach((k,v)->{Material m=Material.matchMaterial(String.valueOf(k));if(m!=null)byId.put(((Number)v).intValue(),m);});
                    int[] values=varints(bytes,s.blocks.length);
                    for(int i=0;i<values.length;i++)s.blocks[i]=byId.getOrDefault(values[i],Material.AIR);
                }else if(root.get("Blocks") instanceof byte[] legacy){
                    byte[] data=root.get("Data") instanceof byte[] d?d:new byte[legacy.length];
                    for(int i=0;i<Math.min(legacy.length,s.blocks.length);i++)s.blocks[i]=legacyMaterial(legacy[i]&255,data[i]&15);
                }else throw new IOException("Unsupported schematic NBT format");
                return s;
            }
        }
        static int num(Object o){return o instanceof Number n?n.intValue():0;}
        static int[] varints(byte[] b,int expected)throws IOException{int[] out=new int[expected];int p=0;for(int i=0;i<expected;i++){int v=0,shift=0;while(true){if(p>=b.length||shift>28)throw new IOException("Invalid BlockData");int x=b[p++]&255;v|=(x&127)<<shift;if((x&128)==0)break;shift+=7;}out[i]=v;}return out;}
        static Material legacyMaterial(int id,int data){
            String name=switch(id){case 0->"AIR";case 1->"STONE";case 2->"GRASS_BLOCK";case 3->"DIRT";case 4->"COBBLESTONE";case 5->"OAK_PLANKS";case 12->"SAND";case 13->"GRAVEL";case 17->"OAK_LOG";case 20->"GLASS";case 35->"WHITE_WOOL";case 41->"GOLD_BLOCK";case 42->"IRON_BLOCK";case 45->"BRICKS";case 49->"OBSIDIAN";case 50->"TORCH";case 54->"CHEST";case 57->"DIAMOND_BLOCK";case 58->"CRAFTING_TABLE";case 61->"FURNACE";case 64->"OAK_DOOR";case 85->"OAK_FENCE";case 98->"STONE_BRICKS";case 102->"GLASS_PANE";case 107->"OAK_FENCE_GATE";case 126->"OAK_SLAB";case 133->"EMERALD_BLOCK";case 155->"QUARTZ_BLOCK";case 159->"WHITE_TERRACOTTA";case 172->"TERRACOTTA";case 173->"COAL_BLOCK";default->"AIR";};
            Material m=Material.matchMaterial(name);return m==null?Material.AIR:m;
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
