# oe-core 635f85b7b8 ("kernel-arch: Move ARCH usage into target classes")
# stopped exporting ARCH, so kvmtool's Makefile would fall back to the
# build host's uname -m.
EXTRA_OEMAKE += 'ARCH="${@oe.kernel.map_kernel_arch(d)}"'
