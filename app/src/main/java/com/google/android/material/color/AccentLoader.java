package com.google.android.material.color;

import android.content.Context;
import androidx.annotation.RequiresApi;
import java.util.Map;

/**
 * Replaces colour resources of a screen with values chosen at run time.
 *
 * Material does this itself for "content based" dynamic colours, but its
 * public entry point also swaps in Material's own palette, which would undo
 * this app's. The part that only loads the table is package-private, hence
 * this class living in Material's package.
 */
public final class AccentLoader {
  private AccentLoader() {}

  @RequiresApi(30)
  public static boolean load(Context context, Map<Integer, Integer> colours) {
    return ResourcesLoaderUtils.addResourcesLoaderToContext(context, colours);
  }
}
