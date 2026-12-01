require recipes-bsp/u-boot/u-boot-common.inc
require recipes-bsp/u-boot/u-boot.inc

DEPENDS += "bc-native dtc-native gnutls-native python3-pyelftools-native qtestsign-native xxd-native"

QCOM_UBOOT_SPL_FIT ?= "0"
QCOM_UBOOT_SPL_FIT_ATF ?= ""
QCOM_UBOOT_SPL_FIT_TEE ?= ""

# BL31 and OP-TEE go into the FIT, swiv annotates the SPL before signing.
DEPENDS += "${@bb.utils.contains('QCOM_UBOOT_SPL_FIT', '1', '${QCOM_UBOOT_SPL_FIT_ATF} ${QCOM_UBOOT_SPL_FIT_TEE} swiv-build-utility-native', '', d)}"

COMPATIBLE_MACHINE:aarch64 = "(qcom)"

PV = "2026.10+git"

# tag: qcom-next-v2026.10-20261106
SRCREV = "0766fef311064ef58a78282fd92c1eed74aa494b"
SRCBRANCH = "nobranch=1"

SRC_URI = "git://github.com/qualcomm-linux/u-boot.git;${SRCBRANCH};protocol=https;name=uboot"
SRC_URI += " \
    file://0001-Add-support-for-OpenSSL-Provider-API.patch \
    file://0002-configs-qcom-re-enable-the-SoC-clock-drivers-in-SPL.patch \
    file://0003-mmc-msm_sdhci-keep-SDR12-timing-for-eMMC-high-speed.patch \
    file://0004-dts-upstream-import-the-Eliza-device-trees-from-v7.3.patch \
    file://0005-clk-qcom-add-the-Eliza-GCC-and-TCSR-clock-driver.patch \
    file://0006-clk-qcom-rpmh-add-Eliza.patch \
    file://0007-pinctrl-qcom-add-the-Eliza-pinctrl-driver.patch \
    file://0008-board-qualcomm-add-the-Eliza-MTP-and-CQS-EVK.patch \
    file://0009-arm-dts-eliza-reserve-the-rest-of-the-DARE-regions.patch \
    file://0010-FROMLIST-arm64-dts-qcom-eliza-add-the-APSS-watchdog.patch \
    file://0011-arm-dts-eliza-enable-the-APSS-watchdog.patch \
    file://0012-iommu-qcom-smmu-leave-a-disabled-SMMU-alone-in-EL2.patch \
    file://0013-spmi-msm-support-the-multi-bus-v7-arbiter-binding.patch \
    file://0014-reboot-mode-add-dm_reboot_mode_set.patch \
    file://0015-fastboot-store-the-reboot-reason-in-a-reboot-mode-de.patch \
    file://0016-phy-qcom-qmp-combo-select-PCS-register-offsets-per-v.patch \
    file://0017-phy-qcom-qmp-combo-leave-the-supplies-on-at-exit.patch \
    file://0018-phy-qcom-qmp-combo-enable-the-optional-ref-clock.patch \
    file://0019-phy-qcom-qmp-combo-add-SM8650-support.patch \
    file://0020-clk-qcom-eliza-add-the-USB-3-PHY-clocks-resets-and-G.patch \
    file://0021-power-regulator-qcom-rpmh-add-PMR735D.patch \
    file://0022-configs-qcom-enable-the-QMP-USB3-DP-combo-PHY.patch \
    file://0023-mach-snapdragon-set-the-platform-variable-from-the-S.patch \
    file://0025-mmc-msm_sdhci-do-not-offer-HS400-at-100-MHz-and-belo.patch \
    file://0026-mmc-msm_sdhci-use-the-feedback-clock-at-100-MHz-and-.patch \
    file://0027-pinctrl-qcom-eliza-add-the-QUP-1-SE-4-I2C-function.patch \
    file://0028-dts-upstream-eliza-evk-enable-I2C-4-and-its-GPIO-exp.patch \
    file://disable-eficapsule-tool.cfg \
    file://efi-rt-volatile-store.cfg \
    ${@bb.utils.contains('MACHINE_FEATURES', 'optee', 'file://tfa-optee.cfg', '', d)} \
    ${@bb.utils.contains('MACHINE_FEATURES', 'kvm', 'file://gunyah-exit.cfg', '', d)} \
    ${@bb.utils.contains('SPL_SIGN_ENABLE', '1', 'file://spl-fit-signature.cfg', '', d)} \
"

# qcom_defconfig points fastboot flash/erase at scsi device 4 (UFS); the
# Eliza EVK boots from eMMC. Its U-Boot has no lock state, so fastboot
# reports it unlocked.
SRC_URI:append:eliza-evk-emmc-open-fw = " \
    file://fastboot-emmc.cfg \
    file://0024-board-qualcomm-report-the-EVK-as-unlocked-to-fastboo.patch \
"

# u-boot.inc writes .scmversion only when none exists, and U-Boot reads the
# copy in ${S}, which do_configure[cleandirs] leaves alone: a work directory
# left by an interrupted build would keep the previous UBOOT_LOCALVERSION.
do_compile:prepend() {
    rm -f ${B}/.scmversion ${S}/.scmversion
}

python __anonymous() {
    ubootconfig = (d.getVar('UBOOT_CONFIG') or "").split()

    if len(ubootconfig) > 0:
        for config in ubootconfig:
            # Get the MBN header version for this specific config
            mbn_header = d.getVarFlag('BOARD_MBN_HEADER', config)

            if not mbn_header:
                mbn_header = ""

            d.appendVar('BOARD_MBN_HEADER', mbn_header + " ? ")
}

uboot_compile_config:append() {
    config_mbn_header=$(uboot_config_get_indexed_value "${BOARD_MBN_HEADER}" $i)

    if [ "${QCOM_UBOOT_SPL_FIT}" = "1" ]; then
        # Where uboot-sign's /incbin/ defaults expect them.
        install -m 0644 ${RECIPE_SYSROOT}/firmware/${QCOM_UBOOT_SPL_FIT_ATF}/bl31.bin ${B}/${builddir}/bl31.bin
        install -m 0644 ${RECIPE_SYSROOT}${nonarch_base_libdir}/firmware/tee-raw.bin ${B}/${builddir}/tee-raw.bin
    fi
}

# Rebuild the SPL ELF after uboot-sign, add the SWIV segment and sign it as TZ.
uboot_assemble_fitimage_helper:append() {
    if [ "${QCOM_UBOOT_SPL_FIT}" = "1" ]; then
        mbn_header=$(uboot_config_get_indexed_value "${BOARD_MBN_HEADER}" $i)
        [ -n "${mbn_header}" ] || mbn_header="v6"

        rm -f spl/u-boot-spl.elf
        (unset LDFLAGS CFLAGS; oe_runmake -C ${S} O=${B}/${builddir} ${UBOOT_MAKE_OPTS} spl/u-boot-spl.elf)

        export CRYPTOGRAPHY_OPENSSL_NO_LEGACY=1
        swiv_build_utility u-boot-spl-swiv.elf spl/u-boot-spl.elf ${QCOM_FW_SWIV_PLATFORM}
        qtestsign -${mbn_header} tz -o u-boot-spl.mbn u-boot-spl-swiv.elf
        rm -f u-boot-spl-swiv.elf
    fi
}

uboot_deploy_config:append() {
    if [ "${QCOM_UBOOT_SPL_FIT}" = "1" ]; then
        if [ -f ${B}/${builddir}/u-boot-spl.mbn ]; then
            install -m 0644 ${B}/${builddir}/u-boot-spl.mbn ${DEPLOYDIR}/u-boot-spl-${type}.mbn
        fi
    elif [ -f ${B}/${builddir}/u-boot.mbn ]; then
        install -m 0644 ${B}/${builddir}/u-boot.mbn ${DEPLOYDIR}/u-boot-${type}.mbn
    fi
}
