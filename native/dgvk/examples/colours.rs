//! Draws changing colours through this library like a game would: colours LIBRARY WIDTH HEIGHT FRAMES. DG_SOCKET names the app.

use ash::vk;
use std::ffi::{c_char, CString};

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let (w, h, frames): (u32, u32, u32) = (a[2].parse().unwrap(), a[3].parse().unwrap(), a[4].parse().unwrap());
    unsafe {
        let path = CString::new(a[1].as_str()).unwrap();
        let library = libc::dlopen(path.as_ptr(), libc::RTLD_NOW);
        assert!(!library.is_null(), "{:?}", std::ffi::CStr::from_ptr(libc::dlerror()));
        let gipa: vk::PFN_vkGetInstanceProcAddr = std::mem::transmute(libc::dlsym(library, c"vkGetInstanceProcAddr".as_ptr()));
        let entry = ash::Entry::from_static_fn(ash::StaticFn { get_instance_proc_addr: gipa });
        let app = vk::ApplicationInfo::default().api_version(vk::API_VERSION_1_3);
        let names: [*const c_char; 2] = [c"VK_KHR_surface".as_ptr(), c"VK_EXT_headless_surface".as_ptr()];
        let instance = entry.create_instance(&vk::InstanceCreateInfo::default().application_info(&app).enabled_extension_names(&names), None).expect("instance");
        let gpu = instance.enumerate_physical_devices().expect("chips")[0];
        let p = instance.get_physical_device_properties(gpu);
        println!("{:?} Vulkan {}.{}.{}", p.device_name_as_c_str().unwrap(), vk::api_version_major(p.api_version), vk::api_version_minor(p.api_version), vk::api_version_patch(p.api_version));
        let queues = [vk::DeviceQueueCreateInfo::default().queue_family_index(0).queue_priorities(&[1.0])];
        let wanted = [c"VK_KHR_swapchain".as_ptr()];
        let device = instance.create_device(gpu, &vk::DeviceCreateInfo::default().queue_create_infos(&queues).enabled_extension_names(&wanted), None).expect("device");
        let queue = device.get_device_queue(0, 0);
        let surface = ash::ext::headless_surface::Instance::new(&entry, &instance)
            .create_headless_surface(&vk::HeadlessSurfaceCreateInfoEXT::default().flags(vk::HeadlessSurfaceCreateFlagsEXT::from_raw(0x10020)), None).expect("surface");
        let chains = ash::khr::swapchain::Device::new(&instance, &device);
        let chain = chains.create_swapchain(&vk::SwapchainCreateInfoKHR::default().surface(surface).min_image_count(3).image_format(vk::Format::B8G8R8A8_UNORM)
            .image_color_space(vk::ColorSpaceKHR::SRGB_NONLINEAR).image_extent(vk::Extent2D { width: w, height: h }).image_array_layers(1)
            .image_usage(vk::ImageUsageFlags::TRANSFER_DST | vk::ImageUsageFlags::COLOR_ATTACHMENT).pre_transform(vk::SurfaceTransformFlagsKHR::IDENTITY)
            .composite_alpha(vk::CompositeAlphaFlagsKHR::OPAQUE).present_mode(vk::PresentModeKHR::FIFO).clipped(true), None).expect("swapchain");
        let images = chains.get_swapchain_images(chain).unwrap();
        let pool = device.create_command_pool(&vk::CommandPoolCreateInfo::default().flags(vk::CommandPoolCreateFlags::RESET_COMMAND_BUFFER), None).unwrap();
        let commands = device.allocate_command_buffers(&vk::CommandBufferAllocateInfo::default().command_pool(pool).command_buffer_count(1)).unwrap()[0];
        let (ready, drawn) = (device.create_semaphore(&Default::default(), None).unwrap(), device.create_semaphore(&Default::default(), None).unwrap());
        let done = device.create_fence(&Default::default(), None).unwrap();
        let range = vk::ImageSubresourceRange { aspect_mask: vk::ImageAspectFlags::COLOR, level_count: 1, layer_count: 1, ..Default::default() };
        let start = std::time::Instant::now();
        for n in 0..frames {
            let (i, _) = chains.acquire_next_image(chain, u64::MAX, ready, vk::Fence::null()).expect("acquire");
            let image = images[i as usize];
            device.begin_command_buffer(commands, &vk::CommandBufferBeginInfo::default()).unwrap();
            let turn = |old, new| vk::ImageMemoryBarrier::default().old_layout(old).new_layout(new).image(image).subresource_range(range)
                .src_access_mask(vk::AccessFlags::MEMORY_WRITE).dst_access_mask(vk::AccessFlags::MEMORY_WRITE | vk::AccessFlags::MEMORY_READ);
            let all = vk::PipelineStageFlags::ALL_COMMANDS;
            device.cmd_pipeline_barrier(commands, all, all, Default::default(), &[], &[], &[turn(vk::ImageLayout::UNDEFINED, vk::ImageLayout::TRANSFER_DST_OPTIMAL)]);
            // Red first, then blue, so that swapped colours show.
            let f = n as f32 / frames as f32;
            device.cmd_clear_color_image(commands, image, vk::ImageLayout::TRANSFER_DST_OPTIMAL, &vk::ClearColorValue { float32: [1.0 - f, 0.25, f, 1.0] }, &[range]);
            device.cmd_pipeline_barrier(commands, all, all, Default::default(), &[], &[], &[turn(vk::ImageLayout::TRANSFER_DST_OPTIMAL, vk::ImageLayout::PRESENT_SRC_KHR)]);
            device.end_command_buffer(commands).unwrap();
            let (waits, stages, signals, list) = ([ready], [all], [drawn], [commands]);
            device.queue_submit(queue, &[vk::SubmitInfo::default().wait_semaphores(&waits).wait_dst_stage_mask(&stages).command_buffers(&list).signal_semaphores(&signals)], done).unwrap();
            device.wait_for_fences(&[done], true, u64::MAX).unwrap();
            device.reset_fences(&[done]).unwrap();
            let (list, at) = ([chain], [i]);
            chains.queue_present(queue, &vk::PresentInfoKHR::default().wait_semaphores(&signals).swapchains(&list).image_indices(&at)).expect("present");
        }
        println!("{frames} frames in {:.1} s", start.elapsed().as_secs_f32());
        device.device_wait_idle().unwrap();
        chains.destroy_swapchain(chain, None);
    }
}
