import { rsbuildConfig } from "@halo-dev/ui-plugin-bundler-kit/rsbuild";
import { UnoCSSRspackPlugin } from "@unocss/webpack/rspack";

export default rsbuildConfig({
  rsbuild: {
    resolve: {
      alias: {
        "@": "./src",
      },
    },
    tools: {
      rspack: {
        plugins: [UnoCSSRspackPlugin()],
      },
    },
  },
});
