rootProject.name = "bestnode-server"

include("protocol", "server")

project(":protocol").name = "bestnode-protocol"
project(":server").name = "bestnode-server"
