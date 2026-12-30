import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import LazyImage from "../LazyImage.vue";

describe("LazyImage", () => {
  it("reloads on src changes after success or error and ignores a late event from a previous image", async () => {
    const wrapper = mount(LazyImage, {
      props: { src: "/first.png", alt: "Computer" },
      slots: { loading: "Loading", error: "Unavailable" },
    });
    const first = wrapper.get("img");
    expect(first.attributes("loading")).toBe("lazy");
    expect(wrapper.text()).toBe("Loading");
    await first.trigger("load");
    expect(wrapper.text()).toBe("");
    await wrapper.setProps({ src: "/second.png", alt: "Phone" });
    const second = wrapper.get("img");
    expect(second.attributes()).toMatchObject({ src: "/second.png", alt: "Phone" });
    expect(wrapper.text()).toBe("Loading");
    await first.trigger("error");
    expect(wrapper.text()).toBe("Loading");
    await second.trigger("error");
    expect(wrapper.text()).toBe("Unavailable");
    expect(wrapper.find("img").exists()).toBe(false);
    await wrapper.setProps({ src: "/third.png" });
    expect(wrapper.get("img").attributes("src")).toBe("/third.png");
    await wrapper.get("img").trigger("load");
    expect(wrapper.text()).toBe("");
    await wrapper.setProps({ src: "" });
    expect(wrapper.text()).toBe("Unavailable");
    wrapper.unmount();
  });
});
