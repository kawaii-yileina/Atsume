package com.elaina.search.script.error;

/**
 * 脚本未实现 detail 函数：图集详情解析在脚本层不可用时抛出，
 * 调用方据此回退到通用解析（WordPress / HTML），不属于脚本故障。
 *
 * @author elaina
 */
public class ScriptNoDetailException extends ScriptExecutionException {

    public ScriptNoDetailException(String scriptName) {
        super("脚本未实现 detail(url) 函数: " + scriptName);
    }
}
