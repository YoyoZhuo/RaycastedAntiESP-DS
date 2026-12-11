/*
 * SPDX-License-Identifier: AGPL-3.0-only
 * Copyright © 2026 Cubicake.
 * This file is part of RaycastedAntiESP.
 * RaycastedAntiESP is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License v3.0 only, which can be accessed at https://www.gnu.org/licenses/agpl-3.0.html.
 * See README.md for warranty disclaimer and further information.
 */

package games.cubi.raycastedantiesp.paper.packets;

import net.minecraft.world.level.block.Block;
import games.cubi.logs.Logger;
import games.cubi.raycastedantiesp.core.chunks.BlockInfoResolver;
import games.cubi.raycastedantiesp.core.chunks.OcclusionPolicy;
import games.cubi.raycastedantiesp.packetevents.config.PacketEventsBlockProcessorConfig;
import games.cubi.raycastedantiesp.paper.RaycastedAntiESP;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.Material;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class PacketEventsPaperBlockInfoResolver implements BlockInfoResolver {
    private final boolean[] occlusionArray;
    /** Raw Bukkit TileState capability, before plugin config overrides. */
    private final boolean[] rawTileEntityArray;
    /** Anti-ESP managed tile entity state, after exemptions and force-includes. */
    private final boolean[] tileEntityArray;

    public static PacketEventsPaperBlockInfoResolver get;
    /** Applies the configured occlusion overrides on top of what Bukkit reports for each block. */
    private final OcclusionPolicy occlusionPolicy;
    /** Configured block names which matched no block, reported once the scan knows every name it saw. */
    private final Set<String> unmatchedOverrideNames = new HashSet<>();

    public PacketEventsPaperBlockInfoResolver() {
        get = this;
        PacketEventsBlockProcessorConfig startupConfig = RaycastedAntiESP.getConfigManager() == null ? null
                : RaycastedAntiESP.getConfigManager().getExtensionConfig(PacketEventsBlockProcessorConfig.class);
        occlusionPolicy = startupConfig == null
                ? new OcclusionPolicy(Set.of(), Set.of())
                : new OcclusionPolicy(Set.copyOf(startupConfig.alwaysOccludingBlocks()), Set.copyOf(startupConfig.neverOccludingBlocks()));
        boolean[][] result = iterateBlockIDs(false);
        occlusionArray = result[0];
        rawTileEntityArray = result[1];
        tileEntityArray = Arrays.copyOf(rawTileEntityArray, rawTileEntityArray.length);
        PacketEventsBlockProcessorConfig config = RaycastedAntiESP.getConfigManager().getExtensionConfig(PacketEventsBlockProcessorConfig.class);
        if (config != null) {
            for (int blockStateId : config.tileEntityExemptedIds()) {
                if (blockStateId >= 0 && blockStateId < tileEntityArray.length) {
                    tileEntityArray[blockStateId] = false;
                }
            }
            for (int blockStateId : config.tileEntityForceIncludedIds()) {
                if (blockStateId >= 0 && blockStateId < tileEntityArray.length) {
                    tileEntityArray[blockStateId] = true;
                }
            }
        }
    }

    /** Builds the lookup tables using the same global block state IDs that Paper sends to clients. */
    public boolean[][] iterateBlockIDs(boolean materialToIDMode) {
        var states = Block.BLOCK_STATE_REGISTRY;
        boolean[][] result = new boolean[2][states.size()];
        Set<String> seenBlockKeys = new HashSet<>();

        for (var state : states) {
            int id = states.getId(state);
            BlockData blockData = CraftBlockData.fromData(state);
            Material material = blockData.getMaterial();
            String blockKey = material.getKey().toString();
            seenBlockKeys.add(blockKey);
            if (materialToIDMode && material != Material.AIR) {
                Logger.info(blockData.getAsString() + id, 1);
            }

            boolean doubleSlab = blockData instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE;
            result[0][id] = occlusionPolicy.occludes(blockKey, material.isOccluding(), doubleSlab);
            try {
                result[1][id] = blockData.createBlockState() instanceof TileState;
            } catch (Exception ignored) {
                // Some states cannot create a detached Bukkit block state.
            }
        }
        recordUnmatchedOverrideNames(seenBlockKeys);
        return result;
    }

    /**
     * Remembers configured block names which matched nothing, so a typo is reported rather than silently ignored.
     * Collected here because only the scan knows which block names actually exist on this server version.
     */
    private void recordUnmatchedOverrideNames(Set<String> seenBlockKeys) {
        unmatchedOverrideNames.clear();
        unmatchedOverrideNames.addAll(occlusionPolicy.unmatchedEntries(seenBlockKeys));
        if (!unmatchedOverrideNames.isEmpty()) {
            Logger.warning("These occlusion override entries matched no block on this server version and were"
                    + " ignored: " + String.join(", ", unmatchedOverrideNames)
                    + ". Entries are namespaced block names, optionally with * standing for any run of characters,"
                    + " for example minecraft:oak_stairs or *_stairs.", 3, PacketEventsPaperBlockInfoResolver.class);
        }
    }

    @Override
    public boolean isOccluding(int blockStateID) {
        if (blockStateID < 0 || blockStateID >= occlusionArray.length) {
            return false; // Default to non-occluding for invalid IDs, should be safe since invalid IDs shouldn't exist in the world
        }
        return occlusionArray[blockStateID];
    }

    @Override
    public boolean isTileEntity(int blockStateID) {
        if (blockStateID < 0 || blockStateID >= tileEntityArray.length) {
            return false; // Default to non-tile-entity for invalid IDs, should be safe since invalid IDs shouldn't exist in the world
        }
        return tileEntityArray[blockStateID];
    }

    @Override
    public boolean hasBlockEntityData(int blockStateID) {
        if (blockStateID < 0 || blockStateID >= rawTileEntityArray.length) {
            return false; // Default to non-block-entity for invalid IDs, should be safe since invalid IDs shouldn't exist in the world
        }
        return rawTileEntityArray[blockStateID];
    }

    public boolean[] dumpOcclusionArray() {
        return occlusionArray;
    }

    private boolean[] dumpTileEntityArray() {
        return tileEntityArray;
    }
}
