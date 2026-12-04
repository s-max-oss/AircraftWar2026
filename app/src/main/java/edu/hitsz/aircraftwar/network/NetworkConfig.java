package edu.hitsz.aircraftwar.network;

import edu.hitsz.aircraftwar.BuildConfig;
import edu.hitsz.aircraftwar.core.battle.BattleProtocol;

/**
 * 网络默认值：来自 {@code BuildConfig}，大厅页允许用户手填覆盖（AGENTS §9）。
 *
 * <p>为什么不在代码里写字符串：模拟器用 10.0.2.2、真机用局域网 IP、部署到云上又是另一个 IP；
 * 默认值集中在这里，换环境只改构建配置或大厅输入，不改业务代码。
 */
public final class NetworkConfig {

    private NetworkConfig() {
    }

    public static String defaultHost() {
        return BuildConfig.BATTLE_HOST;
    }

    public static int defaultBattlePort() {
        return BuildConfig.BATTLE_PORT > 0 ? BuildConfig.BATTLE_PORT : BattleProtocol.DEFAULT_BATTLE_PORT;
    }

    public static String rankingBaseUrl() {
        return rankingBaseUrl(BuildConfig.BATTLE_HOST);
    }

    /** 大厅手填了 IP 时，云榜跟随同一个 IP（端口固定 8080）。 */
    public static String rankingBaseUrl(String host) {
        return "http://" + host + ":" + BattleProtocol.DEFAULT_RANKING_PORT;
    }
}
