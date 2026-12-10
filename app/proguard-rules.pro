# S6：Gson 反射映射规则。
#
# CloudRank 的字段名就是服务端 JSON 的 key（协议的一部分），Gson 2.11 自带的
# gson.pro 只对 @SerializedName 字段做 keep，本工程 DTO 没写注解，必须在 R8
# 全量模式下显式保留，否则真机 release 拉云榜会拿到 null/0。
-keep class edu.hitsz.aircraftwar.network.CloudRank { *; }
