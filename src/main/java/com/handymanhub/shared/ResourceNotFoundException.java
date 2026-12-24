package com.handymanhub.shared;

public class ResourceNotFoundException extends RuntimeException{
    public ResourceNotFoundException(String resource,Long id){
        super(resource +" not found with id:"+id);
    }

    // For lookups by something other than an id, e.g. a trade code.
    public ResourceNotFoundException(String message){
        super(message);
    }
}
