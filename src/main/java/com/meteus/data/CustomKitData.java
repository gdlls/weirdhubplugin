package com.meteus.data;

import com.meteus.kit.FoodPolicy;
import com.meteus.kit.Kit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.io.BukkitObjectInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

public final class CustomKitData implements Cloneable {

    private String name;
    private final ItemStack[] items = new ItemStack[36];
    private final ItemStack[] armor = new ItemStack[4]; // 0=boots, 1=leggings, 2=chestplate, 3=helmet (Bukkit 규약. Kit[0=투구]와 반대 — 직접 배열 복사 금지)
    private ItemStack offHand;

    public CustomKitData(String name) {
        this.name = (name == null || name.isBlank()) ? "Unnamed Kit #1" : name;
    }

    public CustomKitData(String name, ItemStack[] items, ItemStack[] armor, ItemStack offHand) {
        this.name = (name == null || name.isBlank()) ? "Unnamed Kit #1" : name;
        if (items != null) {
            for (int i = 0; i < Math.min(36, items.length); i++) {
                this.items[i] = items[i] != null ? items[i].clone() : null;
            }
        }
        if (armor != null) {
            for (int i = 0; i < Math.min(4, armor.length); i++) {
                this.armor[i] = armor[i] != null ? armor[i].clone() : null;
            }
        }
        this.offHand = offHand != null ? offHand.clone() : null;
    }

    public synchronized String getName() {
        return name;
    }

    public synchronized void setName(String name) {
        this.name = (name == null || name.isBlank()) ? "Unnamed Kit #1" : name;
    }

    public synchronized ItemStack[] getItems() {
        ItemStack[] copy = new ItemStack[36];
        for (int i = 0; i < 36; i++) copy[i] = items[i] != null ? items[i].clone() : null;
        return copy;
    }

    public synchronized ItemStack[] getArmor() {
        ItemStack[] copy = new ItemStack[4];
        for (int i = 0; i < 4; i++) copy[i] = armor[i] != null ? armor[i].clone() : null;
        return copy;
    }

    public synchronized ItemStack getOffHand() {
        return offHand != null ? offHand.clone() : null;
    }

    public synchronized void setOffHand(ItemStack offHand) {
        this.offHand = offHand != null ? offHand.clone() : null;
    }

    public synchronized void setItem(int slot, ItemStack item) {
        if (slot >= 0 && slot < 36) {
            items[slot] = item != null ? item.clone() : null;
        }
    }

    public synchronized void setArmor(int slot, ItemStack item) {
        if (slot >= 0 && slot < 4) {
            armor[slot] = item != null ? item.clone() : null;
        }
    }

    public synchronized void applyTo(Player player, Kit kit) {
        applyTo(player, kit, FoodPolicy.shouldLock(kit));
    }

    public synchronized void applyTo(Player player, Kit kit, boolean hungerLocked) {
        PlayerInventory inv = player.getInventory();
        inv.clear();

        for (int i = 0; i < 36; i++) {
            if (items[i] != null && !items[i].getType().isAir()) {
                inv.setItem(i, items[i].clone());
            }
        }

        ItemStack[] arm = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            arm[i] = armor[i] != null && !armor[i].getType().isAir() ? armor[i].clone() : null;
        }
        inv.setArmorContents(arm);

        if (offHand != null && !offHand.getType().isAir()) {
            inv.setItemInOffHand(offHand.clone());
        } else {
            inv.setItemInOffHand(null);
        }

        FoodPolicy.apply(player, hungerLocked);
    }

    public synchronized String serialize() {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             java.io.DataOutputStream dos = new java.io.DataOutputStream(baos)) {
            dos.writeShort(0x574B);
            dos.writeByte(1);
            dos.writeUTF(name != null ? name : "Kit");
            dos.writeInt(36);
            for (int i = 0; i < 36; i++) {
                writeItem(dos, items[i]);
            }
            dos.writeInt(4);
            for (int i = 0; i < 4; i++) {
                writeItem(dos, armor[i]);
            }
            writeItem(dos, offHand);
            dos.flush();
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize CustomKitData", e);
        }
    }

    public static final int MAX_ITEM_BYTES = 2 * 1024 * 1024;

    private static void writeItem(java.io.DataOutputStream dos, ItemStack item) throws java.io.IOException {
        if (item == null || item.getType().isAir()) {
            dos.writeInt(0);
        } else {
            byte[] bytes = item.serializeAsBytes();
            dos.writeInt(bytes.length);
            dos.write(bytes);
        }
    }

    private static ItemStack readItem(java.io.DataInputStream dis) throws java.io.IOException {
        int len = dis.readInt();
        if (len <= 0) return null;
        if (len > MAX_ITEM_BYTES) {
            throw new java.io.IOException("Item payload exceeds maximum allowed size: " + len);
        }
        byte[] bytes = dis.readNBytes(len);
        if (bytes.length != len) {
            throw new java.io.IOException("Truncated item byte stream: expected " + len + ", got " + bytes.length);
        }
        return ItemStack.deserializeBytes(bytes);
    }

    public static CustomKitData deserialize(String base64) {
        if (base64 == null || base64.isBlank()) return null;
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (raw.length >= 3 && raw[0] == (byte) 0x57 && raw[1] == (byte) 0x4B && raw[2] == 1) {
            try (ByteArrayInputStream bais = new ByteArrayInputStream(raw);
                 java.io.DataInputStream dis = new java.io.DataInputStream(bais)) {
                dis.readShort();
                dis.readByte();
                String name = dis.readUTF();
                CustomKitData kit = new CustomKitData(name);
                int itemCount = dis.readInt();
                if (itemCount < 0 || itemCount > 1000) {
                    return null;
                }
                for (int i = 0; i < itemCount; i++) {
                    ItemStack it = readItem(dis);
                    if (i < 36) {
                        kit.items[i] = it;
                    }
                }
                int armorCount = dis.readInt();
                if (armorCount < 0 || armorCount > 100) {
                    return null;
                }
                for (int i = 0; i < armorCount; i++) {
                    ItemStack it = readItem(dis);
                    if (i < 4) {
                        kit.armor[i] = it;
                    }
                }
                kit.offHand = readItem(dis);
                return kit;
            } catch (Exception e) {
                return null;
            }
        }
        return deserializeLegacy(raw);
    }

    @SuppressWarnings("deprecation")
    private static CustomKitData deserializeLegacy(byte[] raw) {
        try (ByteArrayInputStream bais = new ByteArrayInputStream(raw);
             BukkitObjectInputStream bois = new BukkitObjectInputStream(bais)) {
            String name = bois.readUTF();
            CustomKitData kit = new CustomKitData(name);
            int itemCount = bois.readInt();
            if (itemCount < 0 || itemCount > 1000) return null;
            for (int i = 0; i < itemCount; i++) {
                Object obj = bois.readObject();
                if (i < 36 && obj instanceof ItemStack is) kit.items[i] = is;
            }
            int armorCount = bois.readInt();
            if (armorCount < 0 || armorCount > 100) return null;
            for (int i = 0; i < armorCount; i++) {
                Object obj = bois.readObject();
                if (i < 4 && obj instanceof ItemStack is) kit.armor[i] = is;
            }
            Object off = bois.readObject();
            if (off instanceof ItemStack is) kit.offHand = is;
            return kit;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public synchronized CustomKitData clone() {
        return new CustomKitData(name, items, armor, offHand);
    }
}
