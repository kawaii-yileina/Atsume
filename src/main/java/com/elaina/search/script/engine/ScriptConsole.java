package com.elaina.search.script.engine;

import lombok.extern.slf4j.Slf4j;
import org.graalvm.polyglot.HostAccess;

/**
 * 脚本沙箱内的 console 主机对象：仅提供日志出口，且只打到 DEBUG 级别
 * （脚本输出不应污染业务日志；排查时临时调整包级别即可）
 *
 * @author elaina
 */
@Slf4j
public class ScriptConsole {

    @HostAccess.Export
    public void log(Object message) {
        log.debug("[script-console] {}", message);
    }

    @HostAccess.Export
    public void warn(Object message) {
        log.warn("[script-console] {}", message);
    }

    @HostAccess.Export
    public void error(Object message) {
        log.warn("[script-console-error] {}", message);
    }
}
