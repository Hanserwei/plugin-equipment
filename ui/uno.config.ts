import presetHaloDesignTokens from "@halo-dev/design-tokens/unocss";
import { defineConfig, presetWind3, transformerCompileClass } from "unocss";

export default defineConfig({
  presets: [
    presetWind3({ preflight: false, dark: { dark: '[data-theme="dark"]' } }),
    presetHaloDesignTokens(),
  ],
  transformers: [transformerCompileClass()],
});
